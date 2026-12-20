package cc.miaooo.waves.ordersync.impl.mock

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.exception.BusinessException
import org.springframework.stereotype.Component
import java.math.BigDecimal
import java.util.concurrent.atomic.AtomicBoolean

data class MockSyncConfigDto(
    val enabled: Boolean,
    val autoStart: Boolean,
    val intervalMs: Long,
    val initialDelayMs: Long,
    val batchSize: Int,
    val platforms: List<SalesPlatform>,
    val defaultShopCode: String,
    val skuPool: List<String>,
    val skuRefreshMs: Long,
    val priceMin: BigDecimal,
    val priceMax: BigDecimal,
    val qtyMin: Int,
    val qtyMax: Int,
    val itemsPerOrderMin: Int,
    val itemsPerOrderMax: Int,
    val codePrefix: String,
)

data class MockSyncPatchRequest(
    val intervalMs: Long? = null,
    val initialDelayMs: Long? = null,
    val batchSize: Int? = null,
    val platforms: List<SalesPlatform>? = null,
    val defaultShopCode: String? = null,
    val skuPool: List<String>? = null,
    val skuRefreshMs: Long? = null,
    val priceMin: BigDecimal? = null,
    val priceMax: BigDecimal? = null,
    val qtyMin: Int? = null,
    val qtyMax: Int? = null,
    val itemsPerOrderMin: Int? = null,
    val itemsPerOrderMax: Int? = null,
    val codePrefix: String? = null,
)

/**
 * Mock 同步器运行时状态管理器：支持演示模式下动态启停与全参数热更新。
 */
@Component
class MockSyncState(
    private val props: MockOrderProperties,
) {
    private val running = AtomicBoolean(props.enabled && props.autoStart)

    fun isRunning(): Boolean = running.get()

    fun isAvailable(): Boolean = props.enabled

    fun start(): MockSyncConfigDto {
        if (!props.enabled) {
            throw BusinessException(BusinessException.DEMO_STATE_INVALID, "Mock 同步器未启用（waves.sync.mock.enabled=false）")
        }
        running.set(true)
        return snapshot()
    }

    fun pause(): MockSyncConfigDto {
        running.set(false)
        return snapshot()
    }

    @Synchronized
    fun snapshot(): MockSyncConfigDto = MockSyncConfigDto(
        enabled = props.enabled,
        autoStart = props.autoStart,
        intervalMs = props.intervalMs,
        initialDelayMs = props.initialDelayMs,
        batchSize = props.batchSize,
        platforms = props.platforms.toList(),
        defaultShopCode = props.defaultShopCode,
        skuPool = props.skuPool.toList(),
        skuRefreshMs = props.skuRefreshMs,
        priceMin = props.priceMin,
        priceMax = props.priceMax,
        qtyMin = props.qtyMin,
        qtyMax = props.qtyMax,
        itemsPerOrderMin = props.itemsPerOrderMin,
        itemsPerOrderMax = props.itemsPerOrderMax,
        codePrefix = props.codePrefix,
    )

    @Synchronized
    fun update(patch: MockSyncPatchRequest): MockSyncConfigDto {
        val nextIntervalMs = patch.intervalMs ?: props.intervalMs
        val nextInitialDelayMs = patch.initialDelayMs ?: props.initialDelayMs
        val nextBatchSize = patch.batchSize ?: props.batchSize
        val nextPlatforms = patch.platforms ?: props.platforms
        val nextShopCode = patch.defaultShopCode ?: props.defaultShopCode
        val nextSkuPool = patch.skuPool ?: props.skuPool
        val nextSkuRefreshMs = patch.skuRefreshMs ?: props.skuRefreshMs
        val nextPriceMin = patch.priceMin ?: props.priceMin
        val nextPriceMax = patch.priceMax ?: props.priceMax
        val nextQtyMin = patch.qtyMin ?: props.qtyMin
        val nextQtyMax = patch.qtyMax ?: props.qtyMax
        val nextItemsMin = patch.itemsPerOrderMin ?: props.itemsPerOrderMin
        val nextItemsMax = patch.itemsPerOrderMax ?: props.itemsPerOrderMax
        val nextCodePrefix = patch.codePrefix ?: props.codePrefix

        validate(
            intervalMs = nextIntervalMs,
            initialDelayMs = nextInitialDelayMs,
            batchSize = nextBatchSize,
            platforms = nextPlatforms,
            defaultShopCode = nextShopCode,
            skuRefreshMs = nextSkuRefreshMs,
            priceMin = nextPriceMin,
            priceMax = nextPriceMax,
            qtyMin = nextQtyMin,
            qtyMax = nextQtyMax,
            itemsPerOrderMin = nextItemsMin,
            itemsPerOrderMax = nextItemsMax,
        )

        props.intervalMs = nextIntervalMs
        props.initialDelayMs = nextInitialDelayMs
        props.batchSize = nextBatchSize
        props.platforms = nextPlatforms.toList()
        props.defaultShopCode = nextShopCode.trim()
        props.skuPool = nextSkuPool.map { it.trim() }.filter { it.isNotEmpty() }
        props.skuRefreshMs = nextSkuRefreshMs
        props.priceMin = nextPriceMin
        props.priceMax = nextPriceMax
        props.qtyMin = nextQtyMin
        props.qtyMax = nextQtyMax
        props.itemsPerOrderMin = nextItemsMin
        props.itemsPerOrderMax = nextItemsMax
        props.codePrefix = nextCodePrefix

        return snapshot()
    }

    private fun validate(
        intervalMs: Long,
        initialDelayMs: Long,
        batchSize: Int,
        platforms: List<SalesPlatform>,
        defaultShopCode: String,
        skuRefreshMs: Long,
        priceMin: BigDecimal,
        priceMax: BigDecimal,
        qtyMin: Int,
        qtyMax: Int,
        itemsPerOrderMin: Int,
        itemsPerOrderMax: Int,
    ) {
        if (intervalMs <= 0L) invalid("intervalMs 必须大于 0")
        if (initialDelayMs < 0L) invalid("initialDelayMs 不能小于 0")
        if (batchSize < 1) invalid("batchSize 必须大于等于 1")
        if (platforms.isEmpty()) invalid("platforms 不能为空")
        if (defaultShopCode.isBlank()) invalid("defaultShopCode 不能为空")
        if (skuRefreshMs <= 0L) invalid("skuRefreshMs 必须大于 0")
        if (priceMin < BigDecimal.ZERO) invalid("priceMin 不能小于 0")
        if (priceMin > priceMax) invalid("priceMin 不能大于 priceMax")
        if (qtyMin < 1) invalid("qtyMin 必须大于等于 1")
        if (qtyMin > qtyMax) invalid("qtyMin 不能大于 qtyMax")
        if (itemsPerOrderMin < 1) invalid("itemsPerOrderMin 必须大于等于 1")
        if (itemsPerOrderMin > itemsPerOrderMax) invalid("itemsPerOrderMin 不能大于 itemsPerOrderMax")
    }

    private fun invalid(message: String): Nothing =
        throw BusinessException(BusinessException.DEMO_INVALID_CONFIG, message)
}
