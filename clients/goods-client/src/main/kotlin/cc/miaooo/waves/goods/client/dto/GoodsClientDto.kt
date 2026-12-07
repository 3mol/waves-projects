package cc.miaooo.waves.goods.client.dto

import cc.miaooo.waves.common.enum.SalesStatus
import java.math.BigDecimal

data class SkuClientResponse(
    val id: Long? = null,
    val skuCode: String = "",
    val name: String = "",
    val price: BigDecimal = BigDecimal.ZERO,
)

/**
 * 镜像 waves-goods 的 GoodsResponse 中订单/同步链路所需字段子集。
 * 平台 SKU = 商品刊登；relatedSkuCode 指向产品 SKU（Sku.skuCode）。
 * ON_SALE 状态保证 relatedSkuCode 非空（服务端 updateStatus 强制）。
 */
data class GoodsClientResponse(
    val id: Long? = null,
    val shopCode: String = "",
    val platformSku: String = "",
    val salesPlatform: String = "",
    val salesStatus: SalesStatus = SalesStatus.DRAFT,
    val relatedSkuCode: String? = null,
    val name: String = "",
)

/**
 * 镜像 waves-goods 的 `CreateSingleSkuRequest`，
 * 供其他服务通过 Feign 创建单品 SKU（如 waves-task 的批量导入）。
 *
 * 字段约束与 goods 服务保持一致；服务端 `@Valid` 会再次校验，这里不重复声明。
 */
data class CreateSingleSkuClientRequest(
    val spuCode: String,
    val skuCode: String,
    val name: String,
    val price: BigDecimal,
)
