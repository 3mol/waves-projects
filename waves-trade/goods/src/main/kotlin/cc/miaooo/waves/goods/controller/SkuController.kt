package cc.miaooo.waves.goods.controller

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.goods.dto.*
import cc.miaooo.waves.goods.security.GoodsPermission
import cc.miaooo.waves.goods.security.RequirePermission
import cc.miaooo.waves.goods.service.SkuService
import cc.miaooo.waves.goods.service.SpuService
import jakarta.validation.Valid
import org.springframework.data.domain.PageRequest
import org.springframework.web.bind.annotation.*
import java.math.BigDecimal

@RestController
@RequestMapping("/api/sku")
class SkuController(
    private val skuService: SkuService,
    private val spuService: SpuService
) {

    @RequirePermission(GoodsPermission.SKU_WRITE)
    @PostMapping("/single")
    fun createSingle(@Valid @RequestBody request: CreateSingleSkuRequest): ResponseDto<SkuResponse> {
        return ResponseDto.success(skuService.createSingleSku(request, spuService))
    }

    /** 保存前校验（导入预检查用）：不落库，逐行返回校验结果，与保存共用同一校验规则。 */
    @RequirePermission(GoodsPermission.SKU_WRITE)
    @PostMapping("/validate-batch")
    fun validateBatch(@Valid @RequestBody request: SkuValidateBatchRequest): ResponseDto<List<SkuValidationResponse>> {
        return ResponseDto.success(skuService.validateBatch(request.items, spuService))
    }

    @RequirePermission(GoodsPermission.SKU_WRITE)
    @PostMapping("/bundle")
    fun createBundle(@Valid @RequestBody request: CreateBundleSkuRequest): ResponseDto<SkuResponse> {
        return ResponseDto.success(skuService.createBundleSku(request, spuService))
    }

    @RequirePermission(GoodsPermission.SKU_READ)
    @GetMapping("/{id}")
    fun getById(@PathVariable id: Long): ResponseDto<SkuResponse> {
        return ResponseDto.success(skuService.getSkuById(id))
    }

    @RequirePermission(GoodsPermission.SKU_READ)
    @GetMapping("/code/{skuCode}")
    fun getByCode(@PathVariable skuCode: String): ResponseDto<SkuResponse> {
        return ResponseDto.success(skuService.getSkuByCode(skuCode))
    }

    @RequirePermission(GoodsPermission.SKU_READ)
    @GetMapping
    fun list(): ResponseDto<List<SkuResponse>> {
        return ResponseDto.success(skuService.listSkus())
    }

    @RequirePermission(GoodsPermission.SKU_READ)
    @GetMapping("/page")
    fun listPage(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
    ): ResponseDto<PageResponse<SkuResponse>> {
        return ResponseDto.success(skuService.listSkus(PageRequest.of(page, size)))
    }

    @RequirePermission(GoodsPermission.SKU_READ)
    @GetMapping("/by-spu/{spuCode}")
    fun listBySpu(@PathVariable spuCode: String): ResponseDto<List<SkuSummaryResponse>> {
        return ResponseDto.success(skuService.listSkusBySpuCode(spuCode))
    }

    @RequirePermission(GoodsPermission.SKU_READ)
    @GetMapping("/by-spu/{spuCode}/details")
    fun listDetailsBySpu(@PathVariable spuCode: String): ResponseDto<List<SkuResponse>> =
        ResponseDto.success(skuService.listSkuDetailsBySpuCode(spuCode))

    @RequirePermission(GoodsPermission.SKU_WRITE)
    @PutMapping("/code/{skuCode}")
    fun updateByCode(
        @PathVariable skuCode: String,
        @Valid @RequestBody request: UpdateSkuRequest
    ): ResponseDto<SkuResponse> {
        return ResponseDto.success(skuService.updateSkuByCode(skuCode, request, spuService))
    }

    @RequirePermission(GoodsPermission.SKU_WRITE)
    @PutMapping("/{id}/price")
    fun updatePrice(@PathVariable id: Long, @RequestBody body: Map<String, BigDecimal>): ResponseDto<SkuResponse> {
        val price = body["price"] ?: throw IllegalArgumentException("price不能为空")
        return ResponseDto.success(skuService.updatePrice(id, price))
    }

}
