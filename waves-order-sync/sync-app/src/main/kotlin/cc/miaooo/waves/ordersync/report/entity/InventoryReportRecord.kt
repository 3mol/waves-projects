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

@Entity
@Table(
    name = "inventory_report_record",
    uniqueConstraints = [UniqueConstraint(name = "uk_inv_report_record_req_id", columnNames = ["report_request_id"])],
)
class InventoryReportRecord : BaseEntity() {

    @Column(name = "report_request_id", nullable = false, length = 64)
    var reportRequestId: String = ""

    @Column(name = "shop_code", nullable = false, length = 64)
    var shopCode: String = ""

    @Column(name = "platform_sku", nullable = false, length = 255)
    var platformSku: String = ""

    @Column(name = "sku_code", nullable = false, length = 64)
    var skuCode: String = ""

    @Enumerated(EnumType.STRING)
    @Column(name = "sales_platform", nullable = false, length = 32)
    var salesPlatform: SalesPlatform = SalesPlatform.AMAZON

    @Column(name = "sellable_qty", nullable = false)
    var sellableQty: Int = 0

    @Column(name = "report_version", nullable = false)
    var reportVersion: Long = 0L

    @Column(name = "force_report", nullable = false)
    var forceReport: Boolean = false

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    var status: InventoryReportStatus = InventoryReportStatus.SUCCESS

    @Column(name = "adapter_name", nullable = false, length = 64)
    var adapterName: String = ""

    @Column(name = "external_request_id", length = 128)
    var externalRequestId: String? = null

    @Column(name = "response_message", columnDefinition = "TEXT")
    var responseMessage: String? = null
}
