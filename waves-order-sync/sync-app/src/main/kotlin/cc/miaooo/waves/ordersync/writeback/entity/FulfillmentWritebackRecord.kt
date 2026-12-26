package cc.miaooo.waves.ordersync.writeback.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.ordersync.writeback.WritebackStatus
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import java.time.LocalDateTime

@Entity
@Table(
    name = "fulfillment_writeback_record",
    uniqueConstraints = [
        UniqueConstraint(name = "uk_fulfillment_wb_package_code", columnNames = ["package_code"]),
    ],
)
class FulfillmentWritebackRecord : BaseEntity() {

    @Column(name = "package_code", nullable = false, length = 64)
    var packageCode: String = ""

    @Column(name = "sales_order_code", nullable = false, length = 128)
    var salesOrderCode: String = ""

    @Column(name = "platform_order_no", nullable = false, length = 128)
    var platformOrderNo: String = ""

    @Column(name = "fulfillment_order_code", nullable = false, length = 64)
    var fulfillmentOrderCode: String = ""

    @Column(name = "shipment_code", nullable = false, length = 64)
    var shipmentCode: String = ""

    @Column(name = "channel_code", nullable = false, length = 64)
    var channelCode: String = ""

    @Column(name = "tracking_no", nullable = false, length = 128)
    var trackingNo: String = ""

    @Column(name = "shop_code", nullable = false, length = 64)
    var shopCode: String = ""

    @Enumerated(EnumType.STRING)
    @Column(name = "sales_platform", nullable = false, length = 32)
    var salesPlatform: SalesPlatform = SalesPlatform.INDEPENDENT

    @Column(name = "items_json", nullable = false, columnDefinition = "text")
    var itemsJson: String = "[]"

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    var status: WritebackStatus = WritebackStatus.FAILED

    @Column(name = "adapter_name", nullable = false, length = 64)
    var adapterName: String = "NONE"

    @Column(name = "external_fulfillment_id", length = 128)
    var externalFulfillmentId: String? = null

    @Column(name = "external_shipment_id", length = 128)
    var externalShipmentId: String? = null

    @Column(name = "retry_count", nullable = false)
    var retryCount: Int = 0

    @Column(name = "last_error", columnDefinition = "text")
    var lastError: String? = null

    @Column(name = "last_attempted_at")
    var lastAttemptedAt: LocalDateTime? = null
}
