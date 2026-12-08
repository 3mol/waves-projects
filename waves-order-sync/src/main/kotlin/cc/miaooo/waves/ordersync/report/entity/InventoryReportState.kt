package cc.miaooo.waves.ordersync.report.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.InventoryReportStatus
import cc.miaooo.waves.common.enum.SalesPlatform
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import jakarta.persistence.Version
import java.time.LocalDateTime

@Entity
@Table(
    name = "inventory_report_state",
    uniqueConstraints = [UniqueConstraint(name = "uk_inv_report_state_shop_psku", columnNames = ["shop_code", "platform_sku"])],
)
class InventoryReportState : BaseEntity() {

    @Column(name = "shop_code", nullable = false, length = 64)
    var shopCode: String = ""

    @Column(name = "platform_sku", nullable = false, length = 255)
    var platformSku: String = ""

    @Enumerated(EnumType.STRING)
    @Column(name = "sales_platform", nullable = false, length = 32)
    var salesPlatform: SalesPlatform = SalesPlatform.AMAZON

    @Column(name = "sku_code", nullable = false, length = 64)
    var skuCode: String = ""

    @Column(name = "last_applied_version", nullable = false)
    var lastAppliedVersion: Long = 0L

    @Column(name = "last_reported_qty")
    var lastReportedQty: Int? = null

    @Enumerated(EnumType.STRING)
    @Column(name = "last_status", nullable = false, length = 32)
    var lastStatus: InventoryReportStatus = InventoryReportStatus.SUCCESS

    @Column(name = "last_external_request_id", length = 128)
    var lastExternalRequestId: String? = null

    @Column(name = "last_error", columnDefinition = "TEXT")
    var lastError: String? = null

    @Column(name = "last_reported_at")
    var lastReportedAt: LocalDateTime? = null

    @Version
    @Column(name = "version", nullable = false)
    var version: Long = 0L
}
