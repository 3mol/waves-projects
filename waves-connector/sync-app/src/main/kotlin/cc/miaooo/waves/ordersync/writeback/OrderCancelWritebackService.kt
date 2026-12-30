package cc.miaooo.waves.ordersync.writeback

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.event.SalesOrderCancelled
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.ordersync.spi.PlatformIntegrationException
import cc.miaooo.waves.ordersync.spi.PlatformOrderCancelPusher
import cc.miaooo.waves.ordersync.spi.PlatformPermanentException
import cc.miaooo.waves.ordersync.spi.PushOrderCancelCommand
import cc.miaooo.waves.ordersync.spi.isEnabledForShop
import cc.miaooo.waves.ordersync.writeback.dto.OrderCancelWritebackResponse
import cc.miaooo.waves.ordersync.writeback.entity.OrderCancelWritebackRecord
import cc.miaooo.waves.ordersync.writeback.repository.OrderCancelWritebackRecordRepository
import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.Tags
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.LocalDateTime

@Service
@Transactional
class OrderCancelWritebackService(
    private val recordRepository: OrderCancelWritebackRecordRepository,
    private val cancelPushers: List<PlatformOrderCancelPusher>,
    private val meterRegistry: MeterRegistry? = null,
    private val clock: Clock = Clock.systemDefaultZone(),
) {

    @Autowired
    constructor(
        recordRepository: OrderCancelWritebackRecordRepository,
        cancelPushers: List<PlatformOrderCancelPusher>,
        meterRegistry: MeterRegistry?,
    ) : this(recordRepository, cancelPushers, meterRegistry, Clock.systemDefaultZone())

    private val log = LoggerFactory.getLogger(javaClass)

    fun handleOrderCancelled(event: SalesOrderCancelled): WritebackStatus {
        val p = event.payload
        val shopCode = p.shopCode.trim().uppercase()
        val salesOrderCode = p.salesOrderCode.trim()
        val existing = recordRepository.findBySalesOrderCode(salesOrderCode)
        if (existing != null && existing.status in TERMINAL_STATUSES) {
            log.debug("取消订单回写已处于终态，幂等跳过: salesOrderCode={}, status={}", salesOrderCode, existing.status)
            return existing.status
        }

        val record = existing ?: OrderCancelWritebackRecord().apply {
            this.salesOrderCode = salesOrderCode
        }
        record.platformOrderNo = p.platformOrderNo
        record.shopCode = shopCode
        record.salesPlatform = p.salesPlatform
        record.reason = p.reason

        return executePush(record, throwOnRetryable = true)
    }

    fun retryBySalesOrderCode(salesOrderCode: String): OrderCancelWritebackResponse {
        val record = recordRepository.findBySalesOrderCode(salesOrderCode.trim())
            ?: throw BusinessException(
                BusinessException.SYNC_WRITEBACK_NOT_FOUND,
                "未找到取消订单回写台账: $salesOrderCode",
            )
        if (record.status == WritebackStatus.SUCCESS) {
            return toResponse(record)
        }
        record.retryCount += 1
        executePush(record, throwOnRetryable = false)
        return toResponse(record)
    }

    @Transactional(readOnly = true)
    fun list(
        shopCode: String?,
        status: WritebackStatus?,
        salesOrderCode: String?,
        pageable: Pageable,
    ): PageResponse<OrderCancelWritebackResponse> =
        recordRepository.search(shopCode, status, salesOrderCode, pageable).toResponse(::toResponse)

    private fun executePush(
        record: OrderCancelWritebackRecord,
        throwOnRetryable: Boolean,
    ): WritebackStatus {
        record.lastAttemptedAt = LocalDateTime.now(clock)
        val pusher = cancelPushers.firstOrNull { it.isEnabledForShop(record.salesPlatform, record.shopCode) }
        if (pusher == null) {
            val msg = "平台 ${record.salesPlatform.name}（店铺 ${record.shopCode}）暂无启用的取消订单回写适配器"
            record.status = WritebackStatus.SKIPPED_UNSUPPORTED
            record.adapterName = "NONE"
            record.lastError = msg
            recordRepository.save(record)
            recordMetrics(record.salesPlatform, WritebackStatus.SKIPPED_UNSUPPORTED)
            return WritebackStatus.SKIPPED_UNSUPPORTED
        }

        val command = PushOrderCancelCommand(
            salesOrderCode = record.salesOrderCode,
            platformOrderNo = record.platformOrderNo,
            shopCode = record.shopCode,
            salesPlatform = record.salesPlatform,
            reason = record.reason,
        )
        return try {
            val receipt = pusher.pushOrderCancel(command)
            record.adapterName = receipt.adapterName
            record.status = WritebackStatus.SUCCESS
            record.lastError = null
            recordRepository.save(record)
            recordMetrics(record.salesPlatform, WritebackStatus.SUCCESS)
            WritebackStatus.SUCCESS
        } catch (ex: PlatformPermanentException) {
            record.adapterName = ex.adapterName
            record.status = WritebackStatus.FAILED
            record.lastError = ex.message
            recordRepository.save(record)
            recordMetrics(record.salesPlatform, WritebackStatus.FAILED)
            log.warn(
                "取消订单回写发生永久性失败（台账落 FAILED，不重试）: SO={}, err={}",
                record.salesOrderCode,
                ex.message,
            )
            WritebackStatus.FAILED
        } catch (ex: PlatformIntegrationException) {
            record.adapterName = ex.adapterName
            record.status = WritebackStatus.FAILED
            record.lastError = ex.message
            recordRepository.save(record)
            recordMetrics(record.salesPlatform, WritebackStatus.FAILED)
            if (throwOnRetryable) {
                throw ex
            }
            WritebackStatus.FAILED
        } catch (ex: Exception) {
            record.adapterName = pusher.adapterName
            record.status = WritebackStatus.FAILED
            record.lastError = ex.message
            recordRepository.save(record)
            recordMetrics(record.salesPlatform, WritebackStatus.FAILED)
            if (throwOnRetryable) {
                throw ex
            }
            WritebackStatus.FAILED
        }
    }

    private fun recordMetrics(platform: SalesPlatform, status: WritebackStatus) {
        meterRegistry?.counter(
            "waves_channel_order_cancel_push_total",
            Tags.of("platform", platform.name, "status", status.name),
        )?.increment()
    }

    private fun toResponse(record: OrderCancelWritebackRecord) = OrderCancelWritebackResponse(
        id = record.id,
        salesOrderCode = record.salesOrderCode,
        platformOrderNo = record.platformOrderNo,
        shopCode = record.shopCode,
        salesPlatform = record.salesPlatform,
        reason = record.reason,
        status = record.status,
        adapterName = record.adapterName,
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
