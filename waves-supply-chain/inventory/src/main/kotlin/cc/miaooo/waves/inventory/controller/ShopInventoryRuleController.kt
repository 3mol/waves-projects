package cc.miaooo.waves.inventory.controller

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.inventory.dto.ShopInventoryRuleResponse
import cc.miaooo.waves.inventory.dto.UpsertShopInventoryRuleRequest
import cc.miaooo.waves.inventory.security.InventoryPermission
import cc.miaooo.waves.inventory.security.RequirePermission
import cc.miaooo.waves.inventory.service.ShopInventoryRuleService
import jakarta.validation.Valid
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/inventory/shop-rules")
class ShopInventoryRuleController(
    private val shopInventoryRuleService: ShopInventoryRuleService,
) {

    @RequirePermission(InventoryPermission.SHOP_RULE_READ)
    @GetMapping
    fun listAll(): ResponseDto<List<ShopInventoryRuleResponse>> {
        return ResponseDto.success(shopInventoryRuleService.listAll())
    }

    @RequirePermission(InventoryPermission.SHOP_RULE_READ)
    @GetMapping("/{shopCode}")
    fun getByShopCode(@PathVariable shopCode: String): ResponseDto<ShopInventoryRuleResponse> {
        return ResponseDto.success(shopInventoryRuleService.getByShopCode(shopCode))
    }

    @RequirePermission(InventoryPermission.SHOP_RULE_WRITE)
    @PutMapping("/{shopCode}")
    fun upsert(
        @PathVariable shopCode: String,
        @Valid @RequestBody request: UpsertShopInventoryRuleRequest,
    ): ResponseDto<ShopInventoryRuleResponse> {
        return ResponseDto.success(shopInventoryRuleService.upsert(shopCode, request))
    }
}
