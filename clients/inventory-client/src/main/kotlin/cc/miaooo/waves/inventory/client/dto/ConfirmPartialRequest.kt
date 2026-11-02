package cc.miaooo.waves.inventory.client.dto

import cc.miaooo.waves.common.dto.SkuQty

data class ConfirmPartialRequest(
    val items: List<SkuQty>,
)
