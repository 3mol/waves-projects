package cc.miaooo.waves.ordersync.writeback

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.event.SalesPackageHandedOver
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.ordersync.spi.PlatformIntegrationException
import cc.miaooo.waves.ordersync.spi.PlatformPermanentException
import cc.miaooo.waves.ordersync.spi.PlatformTrackingPusher
import cc.miaooo.waves.ordersync.spi.PushTrackingCommand
import cc.miaooo.waves.ordersync.spi.TrackedItem
import cc.miaooo.waves.ordersync.spi.TrackingWriteStage
import cc.miaooo.waves.ordersync.spi.isEnabledForShop
import cc.miaooo.waves.ordersync.writeback.dto.FulfillmentWritebackResponse
import cc.miaooo.waves.ordersync.writeback.entity.FulfillmentWritebackRecord
import cc.miaooo.waves.ordersync.writeback.repository.FulfillmentWritebackRecordRepository
import com.fasterxml.jackson.core.type.TypeReference
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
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
class TrackingWritebackService(
    private val recordRepository: FulfillmentWritebackRecordRepository,
    private val trackingPushers: List<PlatformTrackingPusher>,
    private val meterRegistry: MeterRegistry? = null,
    private val objectMapper: ObjectMapper = jacksonObjectMapper(),
    private val clock: Clock = Clock.systemDefaultZone(),
) {

    @Autowired
    constructor(
        recordRepository: FulfillmentWritebackRecordRepository,
        trackingPushers: List<PlatformTrackingPusher>,
        meterRegistry: MeterRegistry?,
    ) : this(recordRepository, trackingPushers, meterRegistry, jacksonObjectMapper(), Clock.systemDefaultZone())

    private val log = LoggerFactory.getLogger(javaClass)

    fun handlePackageHandedOver(event: SalesPackageHandedOver): WritebackStatus {
        val p = event.payload
        val shopCode = p.shopCode.trim().uppercase()
        val packageCode = p.packageCode.trim()
        val existing = recordRepository.findByPackageCode(packageCode)
        if (existing != null && existing.status in TERMINAL_STATUSES) {
            log.debug("物流跟踪号回写已处于终态，幂等跳过: packageCode={}, status={}", packageCode, existing.status)
            return existing.status
        }

        val items = p.items.map { TrackedItem(platformSku = it.platformSku, quantity = it.quantity) }
        val record = existing ?: FulfillmentWritebackRecord().apply {
            this.packageCode = packageCode
        }
        record.salesOrderCode = p.salesOrderCode
        record.platformOrderNo = p.platformOrderNo
        record.fulfillmentOrderCode = p.fulfillmentOrderCode
        record.shipmentCode = p.shipmentCode
        record.channelCode = p.channelCode
        record.trackingNo = p.trackingNo
        record.shopCode = shopCode
        record.salesPlatform = p.salesPlatform
        record.itemsJson = objectMapper.writeValueAsString(items)

        return executePush(record, items, throwOnRetryable = true)
    }

    fun retryByPackageCode(packageCode: String): FulfillmentWritebackResponse {
        val record = recordRepository.findByPackageCode(packageCode.trim())
            ?: throw BusinessException(
                BusinessException.SYNC_WRITEBACK_NOT_FOUND,
                "未找到物流回写台账: $packageCode",
            )
        if (record.status == WritebackStatus.SUCCESS) {
            return toResponse(record)
        }
        record.retryCount += 1
        val items = deserializeItems(record.itemsJson)
        executePush(record, items, throwOnRetryable = false)
        return toResponse(record)
    }

    @Transactional(readOnly = true)
    fun list(
        shopCode: String?,
        status: WritebackStatus?,
        packageCode: String?,
        salesOrderCode: String?,
        pageable: Pageable,
    ): PageResponse<FulfillmentWritebackResponse> =
        recordRepository.search(shopCode, status, packageCode, salesOrderCode, pageable).toResponse(::toResponse)

    private fun executePush(
        record: FulfillmentWritebackRecord,
        items: List<TrackedItem>,
        throwOnRetryable: Boolean,
    ): WritebackStatus {
        val now = LocalDateTime.now(clock)
        record.lastAttemptedAt = now

        val pusher = trackingPushers.firstOrNull { it.isEnabledForShop(record.salesPlatform, record.shopCode) }
        if (pusher == null) {
            val msg = "平台 ${record.salesPlatform.name}（店铺 ${record.shopCode}）暂无启用的物流回写适配器"
            record.status = WritebackStatus.SKIPPED_UNSUPPORTED
            record.adapterName = "NONE"
            record.lastError = msg
            recordRepository.save(record)
            recordMetrics(record.salesPlatform, WritebackStatus.SKIPPED_UNSUPPORTED, startNanos = null)
            return WritebackStatus.SKIPPED_UNSUPPORTED
        }

        val command = PushTrackingCommand(
            salesOrderCode = record.salesOrderCode,
            platformOrderNo = record.platformOrderNo,
            shopCode = record.shopCode,
            salesPlatform = record.salesPlatform,
            fulfillmentOrderCode = record.fulfillmentOrderCode,
            packageCode = record.packageCode,
            shipmentCode = record.shipmentCode,
            channelCode = record.channelCode,
            trackingNo = record.trackingNo,
            existingExternalFulfillmentId = record.externalFulfillmentId,
            items = items,
        )
        val startNanos = System.nanoTime()
        return try {
            val receipt = pusher.pushTracking(command)
            record.adapterName = receipt.adapterName
            record.externalFulfillmentId = receipt.externalFulfillmentId
            record.externalShipmentId = receipt.externalShipmentId
            record.status = if (receipt.stage == TrackingWriteStage.SHIPPED) {
                WritebackStatus.SUCCESS
            } else {
                WritebackStatus.FULFILLMENT_CREATED
            }
            record.lastError = null
            recordRepository.save(record)
            recordMetrics(record.salesPlatform, record.status, startNanos)
            record.status
        } catch (ex: PlatformPermanentException) {
            record.adapterName = ex.adapterName
            record.status = WritebackStatus.FAILED
            record.lastError = ex.message
            recordRepository.save(record)
            recordMetrics(record.salesPlatform, WritebackStatus.FAILED, startNanos)
            log.warn(
                "物流跟踪号回写发生永久性失败（台账落 FAILED，不重试）: pkg={}, err={}",
                record.packageCode,
                ex.message,
            )
            WritebackStatus.FAILED
        } catch (ex: PlatformIntegrationException) {
            record.adapterName = ex.adapterName
            record.status = WritebackStatus.FAILED
            record.lastError = ex.message
            recordRepository.save(record)
            recordMetrics(record.salesPlatform, WritebackStatus.FAILED, startNanos)
            if (throwOnRetryable) {
                throw ex
            }
            WritebackStatus.FAILED
        } catch (ex: Exception) {
            record.adapterName = pusher.adapterName
            record.status = WritebackStatus.FAILED
            record.lastError = ex.message
            recordRepository.save(record)
            recordMetrics(record.salesPlatform, WritebackStatus.FAILED, startNanos)
            if (throwOnRetryable) {
                throw ex
            }
            WritebackStatus.FAILED
        }
    }

    private fun deserializeItems(itemsJson: String): List<TrackedItem> =
        if (itemsJson.isBlank()) {
            emptyList()
        } else {
            runCatching {
                objectMapper.readValue(itemsJson, object : TypeReference<List<TrackedItem>>() {})
            }.getOrDefault(emptyList())
        }

    private fun recordMetrics(platform: SalesPlatform, status: WritebackStatus, startNanos: Long?) {
        val registry = meterRegistry ?: return
        registry.counter(
            "waves_channel_tracking_push_total",
            Tags.of("platform", platform.name, "status", status.name),
        ).increment()
        if (startNanos != null) {
            registry.timer(
                "waves_channel_tracking_push_duration",
                Tags.of("platform", platform.name),
            ).record(Duration.ofNanos(System.nanoTime() - startNanos))
        }
    }

    private fun toResponse(record: FulfillmentWritebackRecord) = FulfillmentWritebackResponse(
        id = record.id,
        packageCode = record.packageCode,
        salesOrderCode = record.salesOrderCode,
        platformOrderNo = record.platformOrderNo,
        fulfillmentOrderCode = record.fulfillmentOrderCode,
        shipmentCode = record.shipmentCode,
        channelCode = record.channelCode,
        trackingNo = record.trackingNo,
        shopCode = record.shopCode,
        salesPlatform = record.salesPlatform,
        status = record.status,
        adapterName = record.adapterName,
        externalFulfillmentId = record.externalFulfillmentId,
        externalShipmentId = record.externalShipmentId,
        retryCount = record.retryCount,
        lastError = record.lastError,
        lastAttemptedAt = record.lastAttemptedAt,
        createdAt = record.createdAt,
        updatedAt = record.updatedAt,
    )

    companion object {
        private val TERMINAL_STATUSES = setOf(
            WritebackStatus.SUCCESS,
            WritebackStatus.SKIPPED_UNSUPPORTED,
        )
    }
}
