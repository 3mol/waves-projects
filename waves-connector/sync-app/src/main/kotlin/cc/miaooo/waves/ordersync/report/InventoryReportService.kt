package cc.miaooo.waves.ordersync.report

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.enum.InventoryReportStatus
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.event.SellableInventoryReportRequested
import cc.miaooo.waves.ordersync.document.entity.ExternalProductSkuIndex
import cc.miaooo.waves.ordersync.document.repository.ExternalProductSkuIndexRepository
import cc.miaooo.waves.ordersync.report.dto.InventoryReportRecordResponse
import cc.miaooo.waves.ordersync.report.dto.InventoryReportStateResponse
import cc.miaooo.waves.ordersync.report.dto.MockPlatformStockResponse
import cc.miaooo.waves.ordersync.report.entity.InventoryReportRecord
import cc.miaooo.waves.ordersync.report.entity.InventoryReportState
import cc.miaooo.waves.ordersync.report.repository.InventoryReportRecordRepository
import cc.miaooo.waves.ordersync.report.repository.InventoryReportStateRepository
import cc.miaooo.waves.ordersync.spi.PlatformInventoryPusher
import cc.miaooo.waves.ordersync.spi.PlatformPermanentException
import cc.miaooo.waves.ordersync.spi.PushInventoryCommand
import cc.miaooo.waves.ordersync.spi.isEnabledForShop
import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.Tags
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Duration
import java.time.LocalDateTime

@Service
@Transactional
class InventoryReportService(
    private val stateRepository: InventoryReportStateRepository,
    private val recordRepository: InventoryReportRecordRepository,
    private val pushers: List<PlatformInventoryPusher>,
    private val skuIndexRepository: ExternalProductSkuIndexRepository? = null,
    private val mockInventoryReporter: MockInventoryReporter? = null,
    private val meterRegistry: MeterRegistry? = null,
    private val clock: Clock = Clock.systemDefaultZone(),
) {

    @Autowired
    constructor(
        stateRepository: InventoryReportStateRepository,
        recordRepository: InventoryReportRecordRepository,
        pushers: List<PlatformInventoryPusher>,
        skuIndexRepository: ExternalProductSkuIndexRepository?,
        mockInventoryReporter: MockInventoryReporter?,
        meterRegistry: MeterRegistry?,
    ) : this(
        stateRepository = stateRepository,
        recordRepository = recordRepository,
        pushers = pushers,
        skuIndexRepository = skuIndexRepository,
        mockInventoryReporter = mockInventoryReporter,
        meterRegistry = meterRegistry,
        clock = Clock.systemDefaultZone(),
    )

    private val log = LoggerFactory.getLogger(javaClass)

    fun handleReportRequest(event: SellableInventoryReportRequested): InventoryReportStatus {
        val payload = event.payload
        val shopCode = payload.shopCode.trim().uppercase()
        val platformSku = payload.platformSku.trim()
        val platform = payload.salesPlatform

        // 1. 请求级幂等去重：终态已落账则直接 ACK 跳过
        val existingRecord = recordRepository.findByReportRequestId(payload.reportRequestId)
        if (existingRecord != null && existingRecord.status in TERMINAL_STATUSES) {
            log.debug("可售库存上报请求已处理，幂等跳过: reportRequestId={}", payload.reportRequestId)
            return existingRecord.status
        }

        val state = stateRepository.findByShopCodeAndPlatformSku(shopCode, platformSku)
            ?: InventoryReportState().apply {
                this.shopCode = shopCode
                this.platformSku = platformSku
            }
        state.salesPlatform = platform
        state.skuCode = payload.skuCode

        // 2. 单调版本号防乱序与防过期 DLT 覆盖
        if (!payload.forceReport && payload.reportVersion <= state.lastAppliedVersion) {
            val msg = "版本过期跳过: incoming=${payload.reportVersion}, applied=${state.lastAppliedVersion}"
            recordRepository.save(
                buildRecord(
                    event = event,
                    shopCode = shopCode,
                    platformSku = platformSku,
                    status = InventoryReportStatus.SKIPPED_STALE,
                    adapterName = "NONE",
                    externalRequestId = null,
                    responseMessage = msg,
                ),
            )
            meterRegistry?.counter("waves_inventory_report_stale_skipped_total")?.increment()
            meterRegistry?.counter(
                "waves_inventory_report_total",
                Tags.of("platform", platform.name, "status", InventoryReportStatus.SKIPPED_STALE.name),
            )?.increment()
            return InventoryReportStatus.SKIPPED_STALE
        }

        // 3. 按 (platform, shopCode) 双维度选择适配器（优先真实平台适配器，未匹配则由启用的 Mock 兜底）
        val pusher = resolvePusher(platform, shopCode)
        if (pusher == null) {
            val msg = "平台 ${platform.name}（店铺 $shopCode）暂无启用的可售库存上报适配器"
            recordRepository.save(
                buildRecord(
                    event = event,
                    shopCode = shopCode,
                    platformSku = platformSku,
                    status = InventoryReportStatus.SKIPPED_UNSUPPORTED,
                    adapterName = "NONE",
                    externalRequestId = null,
                    responseMessage = msg,
                ),
            )
            state.lastStatus = InventoryReportStatus.SKIPPED_UNSUPPORTED
            state.lastError = msg
            stateRepository.save(state)
            meterRegistry?.counter(
                "waves_inventory_report_total",
                Tags.of("platform", platform.name, "status", InventoryReportStatus.SKIPPED_UNSUPPORTED.name),
            )?.increment()
            return InventoryReportStatus.SKIPPED_UNSUPPORTED
        }

        // 4. 直查本地 SKU 库存元数据索引（热路径零额外 HTTP GET），调用适配器并按需回写自愈元数据
        val skuIndex = skuIndexRepository?.findByShopCodeAndPlatformSku(shopCode, platformSku)
        val command = PushInventoryCommand(
            reportRequestId = payload.reportRequestId,
            shopCode = shopCode,
            platformSku = platformSku,
            skuCode = payload.skuCode,
            salesPlatform = platform,
            sellableQty = payload.sellableQty,
            reportVersion = payload.reportVersion,
            forceReport = payload.forceReport,
            externalInventoryMetaJson = skuIndex?.inventorySyncMeta,
        )
        val startNanos = System.nanoTime()
        return try {
            val receipt = pusher.pushInventory(command)
            val refreshedMeta = receipt.refreshedInventoryMetaJson
            if (!refreshedMeta.isNullOrBlank() && skuIndexRepository != null) {
                val targetIndex = skuIndex ?: ExternalProductSkuIndex().apply {
                    this.shopCode = shopCode
                    this.platformSku = platformSku
                    this.salesPlatform = platform
                    this.externalProductId = ""
                    this.externalVariantId = ""
                }
                targetIndex.inventorySyncMeta = refreshedMeta
                skuIndexRepository.save(targetIndex)
            }

            val now = LocalDateTime.now(clock)
            recordRepository.save(
                buildRecord(
                    event = event,
                    shopCode = shopCode,
                    platformSku = platformSku,
                    status = InventoryReportStatus.SUCCESS,
                    adapterName = receipt.adapterName,
                    externalRequestId = receipt.externalRequestId,
                    responseMessage = receipt.message,
                ),
            )
            state.lastAppliedVersion = maxOf(state.lastAppliedVersion, payload.reportVersion)
            state.lastReportedQty = payload.sellableQty
            state.lastStatus = InventoryReportStatus.SUCCESS
            state.lastExternalRequestId = receipt.externalRequestId
            state.lastError = null
            state.lastReportedAt = now
            stateRepository.save(state)

            recordOutcomeMetrics(platform, InventoryReportStatus.SUCCESS, startNanos)
            InventoryReportStatus.SUCCESS
        } catch (ex: PlatformPermanentException) {
            recordRepository.save(
                buildRecord(
                    event = event,
                    shopCode = shopCode,
                    platformSku = platformSku,
                    status = InventoryReportStatus.FAILED,
                    adapterName = ex.adapterName,
                    externalRequestId = null,
                    responseMessage = ex.message,
                ),
            )
            state.lastStatus = InventoryReportStatus.FAILED
            state.lastError = ex.message
            stateRepository.save(state)

            recordOutcomeMetrics(platform, InventoryReportStatus.FAILED, startNanos)
            log.warn(
                "平台可售库存上报发生永久性失败（台账落 FAILED，不重试）: shop={}, platformSku={}, version={}, code={}, err={}",
                shopCode,
                platformSku,
                payload.reportVersion,
                ex.errorCode,
                ex.message,
            )
            InventoryReportStatus.FAILED
        } catch (ex: Exception) {
            recordOutcomeMetrics(platform, InventoryReportStatus.FAILED, startNanos)
            log.warn(
                "平台可售库存上报失败（将交由 Kafka DefaultErrorHandler 重试/DLT）: shop={}, platformSku={}, version={}, err={}",
                shopCode,
                platformSku,
                payload.reportVersion,
                ex.message,
            )
            throw ex
        }
    }

    @Transactional(readOnly = true)
    fun listStates(
        shopCode: String?,
        platformSku: String?,
        salesPlatform: SalesPlatform?,
        pageable: Pageable,
    ): PageResponse<InventoryReportStateResponse> =
        stateRepository.search(shopCode, platformSku, salesPlatform, pageable).toResponse { entity ->
            InventoryReportStateResponse(
                id = entity.id,
                shopCode = entity.shopCode,
                platformSku = entity.platformSku,
                salesPlatform = entity.salesPlatform,
                skuCode = entity.skuCode,
                lastAppliedVersion = entity.lastAppliedVersion,
                lastReportedQty = entity.lastReportedQty,
                lastStatus = entity.lastStatus,
                lastExternalRequestId = entity.lastExternalRequestId,
                lastError = entity.lastError,
                lastReportedAt = entity.lastReportedAt,
                updatedAt = entity.updatedAt,
                createdAt = entity.createdAt,
            )
        }

    @Transactional(readOnly = true)
    fun listRecords(
        shopCode: String?,
        platformSku: String?,
        status: InventoryReportStatus?,
        pageable: Pageable,
    ): PageResponse<InventoryReportRecordResponse> =
        recordRepository.search(shopCode, platformSku, status, pageable).toResponse { entity ->
            InventoryReportRecordResponse(
                id = entity.id,
                reportRequestId = entity.reportRequestId,
                shopCode = entity.shopCode,
                platformSku = entity.platformSku,
                skuCode = entity.skuCode,
                salesPlatform = entity.salesPlatform,
                sellableQty = entity.sellableQty,
                reportVersion = entity.reportVersion,
                forceReport = entity.forceReport,
                status = entity.status,
                adapterName = entity.adapterName,
                externalRequestId = entity.externalRequestId,
                responseMessage = entity.responseMessage,
                createdAt = entity.createdAt,
            )
        }

    @Transactional(readOnly = true)
    fun listMockPlatformStocks(
        shopCode: String?,
        platformSku: String?,
    ): List<MockPlatformStockResponse> {
        val mock = mockInventoryReporter ?: pushers.filterIsInstance<MockInventoryReporter>().firstOrNull()
        return mock?.listStocks(shopCode, platformSku).orEmpty().map { entry ->
            MockPlatformStockResponse(
                shopCode = entry.shopCode,
                platformSku = entry.platformSku,
                skuCode = entry.skuCode,
                salesPlatform = entry.salesPlatform,
                sellableQty = entry.sellableQty,
                reportVersion = entry.reportVersion,
                externalRequestId = entry.externalRequestId,
                updatedAt = entry.updatedAt,
            )
        }
    }

    private fun resolvePusher(platform: SalesPlatform, shopCode: String): PlatformInventoryPusher? {
        val specific = pushers.firstOrNull {
            it !is MockInventoryReporter && it.isEnabledForShop(platform, shopCode)
        }
        if (specific != null) return specific
        return pushers.firstOrNull { it.isEnabledForShop(platform, shopCode) }
    }

    private fun buildRecord(
        event: SellableInventoryReportRequested,
        shopCode: String,
        platformSku: String,
        status: InventoryReportStatus,
        adapterName: String,
        externalRequestId: String?,
        responseMessage: String?,
    ): InventoryReportRecord = InventoryReportRecord().apply {
        this.reportRequestId = event.payload.reportRequestId
        this.shopCode = shopCode
        this.platformSku = platformSku
        this.skuCode = event.payload.skuCode
        this.salesPlatform = event.payload.salesPlatform
        this.sellableQty = event.payload.sellableQty
        this.reportVersion = event.payload.reportVersion
        this.forceReport = event.payload.forceReport
        this.status = status
        this.adapterName = adapterName
        this.externalRequestId = externalRequestId
        this.responseMessage = responseMessage
    }

    private fun recordOutcomeMetrics(platform: SalesPlatform, status: InventoryReportStatus, startNanos: Long) {
        val registry = meterRegistry ?: return
        registry.counter(
            "waves_inventory_report_total",
            Tags.of("platform", platform.name, "status", status.name),
        ).increment()
        registry.timer(
            "waves_inventory_report_duration",
            Tags.of("platform", platform.name),
        ).record(Duration.ofNanos(System.nanoTime() - startNanos))
    }

    companion object {
        private val TERMINAL_STATUSES = setOf(
            InventoryReportStatus.SUCCESS,
            InventoryReportStatus.SKIPPED_STALE,
            InventoryReportStatus.SKIPPED_UNSUPPORTED,
        )
    }
}
