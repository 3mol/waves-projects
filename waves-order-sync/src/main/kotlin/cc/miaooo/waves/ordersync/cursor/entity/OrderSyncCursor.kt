package cc.miaooo.waves.ordersync.cursor.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.SalesPlatform
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import jakarta.persistence.Version

@Entity
@Table(
    name = "order_sync_cursor",
    uniqueConstraints = [UniqueConstraint(name = "uk_order_sync_cursor_adapter_key", columnNames = ["adapter_key"])],
)
class OrderSyncCursor : BaseEntity() {

    @Column(name = "adapter_key", nullable = false, length = 64)
    var adapterKey: String = ""

    @Enumerated(EnumType.STRING)
    @Column(name = "sales_platform", nullable = false, length = 32)
    var salesPlatform: SalesPlatform = SalesPlatform.INDEPENDENT

    @Column(name = "shop_code", nullable = false, length = 64)
    var shopCode: String = ""

    @Column(name = "cursor_timestamp", length = 64)
    var cursorTimestamp: String? = null

    @Column(name = "last_order_id", length = 128)
    var lastOrderId: String? = null

    @Version
    @Column(name = "version", nullable = false)
    var version: Long = 0L
}
