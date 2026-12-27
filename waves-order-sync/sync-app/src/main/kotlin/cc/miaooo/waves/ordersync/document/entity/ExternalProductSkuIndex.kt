package cc.miaooo.waves.ordersync.document.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.SalesPlatform
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes

@Entity
@Table(
    name = "external_product_sku_index",
    uniqueConstraints = [
        UniqueConstraint(name = "uk_ext_product_sku_idx_shop_sku", columnNames = ["shop_code", "platform_sku"]),
    ],
)
class ExternalProductSkuIndex : BaseEntity() {

    @Column(name = "shop_code", nullable = false, length = 64)
    var shopCode: String = ""

    @Enumerated(EnumType.STRING)
    @Column(name = "sales_platform", nullable = false, length = 32)
    var salesPlatform: SalesPlatform = SalesPlatform.INDEPENDENT

    @Column(name = "platform_sku", nullable = false, length = 255)
    var platformSku: String = ""

    @Column(name = "external_product_id", nullable = false, length = 128)
    var externalProductId: String = ""

    @Column(name = "external_variant_id", nullable = false, length = 128)
    var externalVariantId: String = ""

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "inventory_sync_meta", nullable = false, columnDefinition = "jsonb")
    var inventorySyncMeta: String = "{}"

    @Column(name = "source_document_id")
    var sourceDocumentId: Long? = null
}
