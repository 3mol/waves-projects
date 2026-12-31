package cc.miaooo.waves.goods.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.SalesStatus
import jakarta.persistence.CollectionTable
import jakarta.persistence.Column
import jakarta.persistence.ElementCollection
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.FetchType
import jakarta.persistence.JoinColumn
import jakarta.persistence.OrderBy
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint

@Entity
@Table(
    name = "goods",
    uniqueConstraints = [UniqueConstraint(name = "uk_goods_shop_platform_sku", columnNames = ["shop_code", "platform_sku"])],
)
class Goods : BaseEntity() {

    @Column(name = "shop_code", nullable = false, length = 64)
    var shopCode: String = ""

    @Column(name = "platform_sku", nullable = false)
    var platformSku: String = ""

    @Column(name = "related_sku_code")
    var relatedSkuCode: String? = null

    @Column(name = "sales_id", nullable = false)
    var salesId: String = ""

    @Column(nullable = false)
    var name: String = ""

    @Enumerated(EnumType.STRING)
    @Column(name = "sales_status", nullable = false)
    var salesStatus: SalesStatus = SalesStatus.DRAFT

    @Column(name = "sales_platform", nullable = false)
    var salesPlatform: String = ""

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(
        name = "goods_product_attribute_group_code",
        joinColumns = [JoinColumn(name = "goods_id")],
    )
    @Column(name = "group_code")
    @OrderBy
    var productAttributeGroupCodes: MutableList<String> = mutableListOf()

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(
        name = "goods_extra_product_attribute_code",
        joinColumns = [JoinColumn(name = "goods_id")],
    )
    @Column(name = "attribute_code")
    @OrderBy
    var extraProductAttributeCodes: MutableList<String> = mutableListOf()

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(
        name = "goods_product_attribute",
        joinColumns = [JoinColumn(name = "goods_id")],
    )
    @OrderBy("code")
    var productAttributes: MutableList<AttributeTriple> = mutableListOf()

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(
        name = "goods_platform_attribute_group_code",
        joinColumns = [JoinColumn(name = "goods_id")],
    )
    @Column(name = "group_code")
    @OrderBy
    var platformAttributeGroupCodes: MutableList<String> = mutableListOf()

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(
        name = "goods_extra_platform_attribute_code",
        joinColumns = [JoinColumn(name = "goods_id")],
    )
    @Column(name = "attribute_code")
    @OrderBy
    var extraPlatformAttributeCodes: MutableList<String> = mutableListOf()

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(
        name = "goods_platform_attribute",
        joinColumns = [JoinColumn(name = "goods_id")],
    )
    @OrderBy("code")
    var platformAttributes: MutableList<AttributeTriple> = mutableListOf()

}
