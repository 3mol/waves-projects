package cc.miaooo.waves.inventory.service

import cc.miaooo.waves.base.client.BaseExchangeRateFeignClient
import cc.miaooo.waves.common.dto.unwrapOrThrow
import cc.miaooo.waves.common.exception.BusinessException
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Clock
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap

/**
 * 库存域访问 waves-base 汇率主数据的门面（参照 `PurchaseBaseFinanceClient` 模式）。
 */
interface InventoryBaseFinanceClient {
    val baseCurrency: String

    fun resolveRate(fromCurrency: String, toCurrency: String = baseCurrency, asOfDate: LocalDate = LocalDate.now()): BigDecimal

    companion object {
        const val RATE_SCALE = 6
        val IDENTITY_RATE: BigDecimal = BigDecimal.ONE.setScale(RATE_SCALE, RoundingMode.HALF_UP)

        fun normalizeCurrency(code: String?): String =
            code?.trim()?.uppercase()?.takeIf { it.isNotEmpty() } ?: "CNY"
    }
}

object NoOpInventoryBaseFinanceClient : InventoryBaseFinanceClient {
    override val baseCurrency: String = "CNY"

    override fun resolveRate(fromCurrency: String, toCurrency: String, asOfDate: LocalDate): BigDecimal {
        val from = InventoryBaseFinanceClient.normalizeCurrency(fromCurrency)
        val to = InventoryBaseFinanceClient.normalizeCurrency(toCurrency)
        if (from == to) return InventoryBaseFinanceClient.IDENTITY_RATE
        throw BusinessException(
            BusinessException.EXCHANGE_RATE_NOT_FOUND,
            "未启用基础数据汇率服务（waves.base.validation.enabled=false），无法解析汇率 $from -> $to",
        )
    }
}

@Component
class FeignInventoryBaseFinanceClient(
    private val baseExchangeRateFeignClient: BaseExchangeRateFeignClient,
    private val validationEnabled: Boolean,
    baseCurrency: String,
    private val clock: Clock = Clock.systemDefaultZone(),
) : InventoryBaseFinanceClient {

    @Autowired
    constructor(
        baseExchangeRateFeignClient: BaseExchangeRateFeignClient,
        @Value("\${waves.base.validation.enabled:false}")
        validationEnabled: Boolean,
        @Value("\${waves.finance.base-currency:CNY}")
        baseCurrency: String,
    ) : this(baseExchangeRateFeignClient, validationEnabled, baseCurrency, Clock.systemDefaultZone())

    override val baseCurrency: String = InventoryBaseFinanceClient.normalizeCurrency(baseCurrency)

    private data class CacheKey(val from: String, val to: String, val asOf: LocalDate)
    private data class CachedRate(val rate: BigDecimal, val expiresAtMillis: Long)

    private val cache = ConcurrentHashMap<CacheKey, CachedRate>()

    override fun resolveRate(fromCurrency: String, toCurrency: String, asOfDate: LocalDate): BigDecimal {
        val from = InventoryBaseFinanceClient.normalizeCurrency(fromCurrency)
        val to = InventoryBaseFinanceClient.normalizeCurrency(toCurrency)
        if (from == to) return InventoryBaseFinanceClient.IDENTITY_RATE
        if (!validationEnabled) {
            throw BusinessException(
                BusinessException.EXCHANGE_RATE_NOT_FOUND,
                "未启用基础数据汇率服务（waves.base.validation.enabled=false），无法解析汇率 $from -> $to",
            )
        }
        val key = CacheKey(from, to, asOfDate)
        val now = clock.millis()
        val cached = cache[key]
        if (cached != null && now < cached.expiresAtMillis) {
            return cached.rate
        }
        val resolved = baseExchangeRateFeignClient.resolveRate(from, to, asOfDate)
            .unwrapOrThrow()
            .rate
            .setScale(InventoryBaseFinanceClient.RATE_SCALE, RoundingMode.HALF_UP)
        if (resolved.signum() <= 0) {
            throw BusinessException(
                BusinessException.EXCHANGE_RATE_INVALID,
                "解析到非法汇率: $from -> $to = $resolved",
            )
        }
        cache[key] = CachedRate(resolved, now + CACHE_TTL_MS)
        return resolved
    }

    private companion object {
        const val CACHE_TTL_MS = 60_000L
    }
}
