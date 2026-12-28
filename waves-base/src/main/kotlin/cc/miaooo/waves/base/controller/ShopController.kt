package cc.miaooo.waves.base.controller

import cc.miaooo.waves.base.dto.CreateShopRequest
import cc.miaooo.waves.base.dto.ShopResponse
import cc.miaooo.waves.base.dto.UpdateShopRequest
import cc.miaooo.waves.base.security.BaseDomainPermission
import cc.miaooo.waves.base.security.RequirePermission
import cc.miaooo.waves.base.service.ShopService
import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.secret.ShopSecretConfig
import jakarta.validation.Valid
import org.springframework.data.domain.PageRequest
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/base/shops")
class ShopController(
    private val shopService: ShopService,
) {

    @RequirePermission(BaseDomainPermission.SHOP_READ)
    @GetMapping
    fun list(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
        @RequestParam(required = false) salesPlatform: SalesPlatform?,
        @RequestParam(required = false) status: Int?,
        @RequestParam(required = false) keyword: String?,
    ): ResponseDto<PageResponse<ShopResponse>> {
        return ResponseDto.success(shopService.list(PageRequest.of(page, size), salesPlatform, status, keyword))
    }

    @RequirePermission(BaseDomainPermission.SHOP_READ)
    @GetMapping("/active")
    fun listActive(): ResponseDto<List<ShopResponse>> {
        return ResponseDto.success(shopService.listActive())
    }

    @RequirePermission(BaseDomainPermission.SHOP_READ)
    @GetMapping("/{shopCode}")
    fun getByShopCode(@PathVariable shopCode: String): ResponseDto<ShopResponse> {
        return ResponseDto.success(shopService.getByShopCode(shopCode))
    }

    @RequirePermission(BaseDomainPermission.SHOP_WRITE)
    @PostMapping
    fun create(@Valid @RequestBody request: CreateShopRequest): ResponseDto<ShopResponse> {
        return ResponseDto.success(shopService.create(request))
    }

    @RequirePermission(BaseDomainPermission.SHOP_WRITE)
    @PutMapping("/{shopCode}")
    fun update(
        @PathVariable shopCode: String,
        @Valid @RequestBody request: UpdateShopRequest,
    ): ResponseDto<ShopResponse> {
        return ResponseDto.success(shopService.update(shopCode, request))
    }

    @RequirePermission(BaseDomainPermission.SHOP_WRITE)
    @PutMapping("/{shopCode}/secret-config")
    fun updateSecretConfig(
        @PathVariable shopCode: String,
        @RequestBody request: ShopSecretConfig,
    ): ResponseDto<ShopResponse> {
        return ResponseDto.success(shopService.updateSecretConfig(shopCode, request))
    }
}
