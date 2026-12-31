package cc.miaooo.waves.purchase.service

import cc.miaooo.waves.base.client.BaseDictFeignClient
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
 * 采购域访问 waves-base 财务主数据（币种/费用项字典、汇率）的统一门面。
 *
 * 业务服务只依赖本接口：单测用 [NoOpPurchaseBaseFinanceClient] 直接构造被测类（不触网），
 * 运行期由 [FeignPurchaseBaseFinanceClient] 按 `waves.base.validation.enabled` 开关决定是否真正调用 waves-base。
 */
interface PurchaseBaseFinanceClient {

    /** 财务核算本位币（配置 `waves.finance.base-currency`，已去空白并转大写）。 */
    val baseCurrency: String

    /** 校验编码是否命中指定字典类型；不命中时抛出携带 [errorCode] 的业务异常。 */
    fun validateDictCodes(typeCode: String, codes: List<String>, errorCode: Int)

    /**
     * 解析 `fromCurrency -> toCurrency` 的生效汇率（6 位小数）。
     * 同币种恒等返回 `1.000000`；跨币种在未启用基础数据校验时无法解析，
     * 显式抛 [BusinessException.EXCHANGE_RATE_NOT_FOUND]，绝不静默按 1 折算。
     */
    fun resolveRate(fromCurrency: String, toCurrency: String, asOfDate: LocalDate = LocalDate.now()): BigDecimal

    /**
     * 校验币种并锁定单据汇率快照：
     * - 本位币：未传汇率锁定 `1.000000`，传入则必须为 1；
     * - 外币：显式传入的汇率必须大于 0；未传时按当日解析基础数据汇率并锁定，后续主数据修改不影响已锁单据。
     */
    fun lockCurrency(currencyCode: String, exchangeRate: BigDecimal?): PurchaseCurrency {
        val currency = PurchaseCostCalculator.normalizeCurrencyCode(currencyCode)
        validateDictCodes(CURRENCY_DICT_TYPE, listOf(currency), BusinessException.EXCHANGE_RATE_INVALID)
        return PurchaseCurrency(currency, lockExchangeRate(currency, exchangeRate))
    }

    fun lockExchangeRate(currencyCode: String, exchangeRate: BigDecimal?): BigDecimal {
        if (exchangeRate == null) {
            return if (currencyCode == baseCurrency) {
                PurchaseCostCalculator.IDENTITY_RATE
            } else {
                resolveRate(currencyCode, baseCurrency)
            }
        }
        // 先按 6 位小数舍入再判定：极小正数（如 0.0000001）舍入后为 0，同样视为非法，避免落库后变成零汇率
        val requested = exchangeRate.setScale(PurchaseCostCalculator.RATE_SCALE, RoundingMode.HALF_UP)
        val invalid = { message: String -> BusinessException(BusinessException.EXCHANGE_RATE_INVALID, message) }
        if (currencyCode == baseCurrency) {
            if (requested.compareTo(PurchaseCostCalculator.IDENTITY_RATE) != 0) {
                throw invalid("本位币 $currencyCode 的汇率必须为 1: $exchangeRate")
            }
        } else if (requested.signum() <= 0) {
            throw invalid("汇率必须大于 0: currency=$currencyCode, exchangeRate=$exchangeRate")
        }
        return requested
    }

    companion object {
        /** 币种字典类型（waves-base 内置字典）。 */
        const val CURRENCY_DICT_TYPE = "CURRENCY"

        /** 采购附加费用项字典类型（waves-base 内置字典）。 */
        const val COST_ITEM_TYPE_DICT_TYPE = "COST_ITEM_TYPE"
    }
}

/**
 * 默认空实现：不校验字典、不解析跨币种汇率。仅供单测与「未接入 waves-base」的构造路径使用。
 */
object NoOpPurchaseBaseFinanceClient : PurchaseBaseFinanceClient {

    private const val DEFAULT_BASE_CURRENCY = "CNY"

    override val baseCurrency: String = DEFAULT_BASE_CURRENCY

    override fun validateDictCodes(typeCode: String, codes: List<String>, errorCode: Int) = Unit

    override fun resolveRate(fromCurrency: String, toCurrency: String, asOfDate: LocalDate): BigDecimal {
        val from = PurchaseCostCalculator.normalizeCurrencyCode(fromCurrency)
        val to = PurchaseCostCalculator.normalizeCurrencyCode(toCurrency)
        if (from == to) {
            return PurchaseCostCalculator.IDENTITY_RATE
        }
        throw exchangeRateUnresolvable(from, to)
    }
}

/** 未启用基础数据校验时跨币种汇率无法解析的统一报错（提示调用方显式传入汇率）。 */
internal fun exchangeRateUnresolvable(fromCurrency: String, toCurrency: String) = BusinessException(
    BusinessException.EXCHANGE_RATE_NOT_FOUND,
    "未启用基础数据汇率服务（waves.base.validation.enabled=false），无法解析汇率 " +
        "$fromCurrency -> $toCurrency，请显式传入 exchangeRate",
)

/**
 * 经 Feign 访问 waves-base 的实现。汇率解析带 60s 短 TTL 本地缓存：
 * 同一批单据连续建单时不必逐单跨服务取同一个币种对的当日汇率。
 */
@Component
class FeignPurchaseBaseFinanceClient(
    private val baseDictFeignClient: BaseDictFeignClient,
    private val baseExchangeRateFeignClient: BaseExchangeRateFeignClient,
    private val validationEnabled: Boolean,
    baseCurrency: String,
    private val clock: Clock = Clock.systemDefaultZone(),
) : PurchaseBaseFinanceClient {

    // Spring 装配入口：开关与本位币来自配置；主构造器的 clock 仅供单测注入可控时钟。
    // 委托调用必须显式传满 5 个实参：省略 clock 会被解析回本二级构造器自身，形成委托环
    @Autowired
    constructor(
        baseDictFeignClient: BaseDictFeignClient,
        baseExchangeRateFeignClient: BaseExchangeRateFeignClient,
        @Value("\${waves.base.validation.enabled:false}") validationEnabled: Boolean,
        @Value("\${waves.finance.base-currency:CNY}") baseCurrency: String,
    ) : this(baseDictFeignClient, baseExchangeRateFeignClient, validationEnabled, baseCurrency, Clock.systemDefaultZone())

    override val baseCurrency: String = PurchaseCostCalculator.normalizeCurrencyCode(baseCurrency)

    private data class RateCacheKey(
        val fromCurrency: String,
        val toCurrency: String,
        val asOfDate: LocalDate,
    )

    private class CachedRate(val rate: BigDecimal, val cachedAtMillis: Long)

    private val rateCache = ConcurrentHashMap<RateCacheKey, CachedRate>()

    override fun validateDictCodes(typeCode: String, codes: List<String>, errorCode: Int) {
        if (!validationEnabled || codes.isEmpty()) return
        val result = baseDictFeignClient.validateCodes(typeCode, codes).unwrapOrThrow()
        if (!result.valid) {
            throw BusinessException(
                errorCode,
                "字典 $typeCode 存在无效编码: ${result.invalidCodes.joinToString(", ")}",
            )
        }
    }

    override fun resolveRate(fromCurrency: String, toCurrency: String, asOfDate: LocalDate): BigDecimal {
        val from = PurchaseCostCalculator.normalizeCurrencyCode(fromCurrency)
        val to = PurchaseCostCalculator.normalizeCurrencyCode(toCurrency)
        if (from == to) {
            return PurchaseCostCalculator.IDENTITY_RATE
        }
        if (!validationEnabled) {
            throw exchangeRateUnresolvable(from, to)
        }
        val key = RateCacheKey(from, to, asOfDate)
        cachedRate(key)?.let { return it }

        val resolved = baseExchangeRateFeignClient.resolveRate(from, to, asOfDate).unwrapOrThrow().rate
        val rate = resolved.setScale(PurchaseCostCalculator.RATE_SCALE, RoundingMode.HALF_UP)
        if (rate.signum() <= 0) {
            throw BusinessException(
                BusinessException.EXCHANGE_RATE_INVALID,
                "基础数据返回的汇率非法（必须大于 0）: $from -> $to, asOf=$asOfDate, rate=$resolved",
            )
        }
        cacheRate(key, rate)
        return rate
    }

    private fun cachedRate(key: RateCacheKey): BigDecimal? {
        val cached = rateCache[key] ?: return null
        val fresh = clock.millis() - cached.cachedAtMillis < RATE_CACHE_TTL_MILLIS
        if (!fresh) {
            rateCache.remove(key, cached)
            return null
        }
        return cached.rate
    }

    private fun cacheRate(key: RateCacheKey, rate: BigDecimal) {
        // 键为（源币种, 目标币种, 业务日期），正常基数极小；达到上限说明业务日期跨度异常增长，整体清空防止无界膨胀
        if (rateCache.size >= RATE_CACHE_MAX_ENTRIES) {
            rateCache.clear()
        }
        rateCache[key] = CachedRate(rate, clock.millis())
    }

    private companion object {
        const val RATE_CACHE_TTL_MILLIS = 60_000L
        const val RATE_CACHE_MAX_ENTRIES = 1_024
    }
}
