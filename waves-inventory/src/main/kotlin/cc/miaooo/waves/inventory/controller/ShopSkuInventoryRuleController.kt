package cc.miaooo.waves.inventory.controller

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.inventory.dto.ShopSkuInventoryRuleResponse
import cc.miaooo.waves.inventory.dto.UpsertShopSkuInventoryRuleRequest
import cc.miaooo.waves.inventory.security.InventoryPermission
import cc.miaooo.waves.inventory.security.RequirePermission
import cc.miaooo.waves.inventory.service.ShopSkuInventoryRuleService
import jakarta.validation.Valid
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/inventory/shop-sku-rules")
class ShopSkuInventoryRuleController(
    private val shopSkuInventoryRuleService: ShopSkuInventoryRuleService,
) {

    @RequirePermission(InventoryPermission.SHOP_RULE_READ)
    @GetMapping
    fun list(
        @RequestParam(required = false) shopCode: String?,
        @RequestParam(required = false) skuCode: String?,
    ): ResponseDto<List<ShopSkuInventoryRuleResponse>> =
        ResponseDto.success(shopSkuInventoryRuleService.list(shopCode, skuCode))

    @RequirePermission(InventoryPermission.SHOP_RULE_WRITE)
    @PutMapping("/{shopCode}/{skuCode}")
    fun upsert(
        @PathVariable shopCode: String,
        @PathVariable skuCode: String,
        @Valid @RequestBody request: UpsertShopSkuInventoryRuleRequest,
    ): ResponseDto<ShopSkuInventoryRuleResponse> =
        ResponseDto.success(shopSkuInventoryRuleService.upsert(shopCode, skuCode, request))

    @RequirePermission(InventoryPermission.SHOP_RULE_WRITE)
    @DeleteMapping("/{shopCode}/{skuCode}")
    fun delete(
        @PathVariable shopCode: String,
        @PathVariable skuCode: String,
    ): ResponseDto<Unit> {
        shopSkuInventoryRuleService.delete(shopCode, skuCode)
        return ResponseDto.success()
    }
}
