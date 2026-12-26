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
    name = "order_cancel_writeback_record",
    uniqueConstraints = [
        UniqueConstraint(name = "uk_order_cancel_wb_sales_order_code", columnNames = ["sales_order_code"]),
    ],
)
class OrderCancelWritebackRecord : BaseEntity() {

    @Column(name = "sales_order_code", nullable = false, length = 128)
    var salesOrderCode: String = ""

    @Column(name = "platform_order_no", nullable = false, length = 128)
    var platformOrderNo: String = ""

    @Column(name = "shop_code", nullable = false, length = 64)
    var shopCode: String = ""

    @Enumerated(EnumType.STRING)
    @Column(name = "sales_platform", nullable = false, length = 32)
    var salesPlatform: SalesPlatform = SalesPlatform.INDEPENDENT

    @Column(name = "reason", length = 512)
    var reason: String? = null

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    var status: WritebackStatus = WritebackStatus.FAILED

    @Column(name = "adapter_name", nullable = false, length = 64)
    var adapterName: String = "NONE"

    @Column(name = "retry_count", nullable = false)
    var retryCount: Int = 0

    @Column(name = "last_error", columnDefinition = "text")
    var lastError: String? = null

    @Column(name = "last_attempted_at")
    var lastAttemptedAt: LocalDateTime? = null
}
