package cc.miaooo.waves.common.event

import java.math.BigDecimal

data class SourcingSupplierPayload(
    val companyName: String = "",
    val memberId: String? = null,
    val shopUrl: String? = null,
    val shipsFrom: String? = null,
    val isFactory: Boolean? = null,
    val isTrustPassMember: Boolean? = null,
)

data class SourcingPriceTierPayload(
    val minQuantity: Int = 1,
    val maxQuantity: Int? = null,
    val price: BigDecimal = BigDecimal.ZERO,
)

data class SourcingImportedSkuPayload(
    val skuCode: String = "",
    val skuName: String = "",
    val sourceSkuId: String? = null,
    val costPriceCny: BigDecimal = BigDecimal.ZERO,
    val sourceStock: Int? = null,
)

data class SourcingDraftImportedPayload(
    val draftCode: String = "",
    val sourcePlatform: String = "1688",
    val sourceOfferId: String = "",
    val sourceUrl: String = "",
    val spuCode: String = "",
    val title: String = "",
    val currency: String = "CNY",
    val minOrderQuantity: Int? = null,
    val shippingFeeCny: BigDecimal? = null,
    val dropshippingSupported: Boolean? = null,
    val supplier: SourcingSupplierPayload = SourcingSupplierPayload(),
    val priceTiers: List<SourcingPriceTierPayload> = emptyList(),
    val skus: List<SourcingImportedSkuPayload> = emptyList(),
)

/**
 * 1688 货源草稿人工确认入库后发布的跨域领域事件。
 * 由 `waves-purchase` 幂等消费，自动创建/复用供应商并建立 `SkuSupplier` 货源绑定。
 */
class SourcingDraftImported(
    override val aggregateId: String = "",
    override val payload: SourcingDraftImportedPayload = SourcingDraftImportedPayload(),
) : DomainEvent<String, SourcingDraftImportedPayload>()
