package cc.miaooo.waves.goods.controller

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.goods.dto.CreateSpuRequest
import cc.miaooo.waves.goods.dto.UpdateSpuRequest
import cc.miaooo.waves.goods.dto.SpuResponse
import cc.miaooo.waves.goods.dto.SpuDetailResponse
import cc.miaooo.waves.goods.dto.SpuOptionResponse
import cc.miaooo.waves.goods.dto.SpuExistenceRequest
import cc.miaooo.waves.goods.dto.SpuExistenceResponse
import cc.miaooo.waves.goods.security.GoodsPermission
import cc.miaooo.waves.goods.security.RequirePermission
import cc.miaooo.waves.goods.service.SpuService
import jakarta.validation.Valid
import org.springframework.data.domain.PageRequest
import org.springframework.web.bind.annotation.*

@RestController
@RequestMapping("/api/spu")
class SpuController(private val spuService: SpuService) {

    @RequirePermission(GoodsPermission.SPU_WRITE)
    @PostMapping
    fun create(@Valid @RequestBody request: CreateSpuRequest): ResponseDto<SpuResponse> {
        return ResponseDto.success(spuService.createSpu(request))
    }

    /**
     * 数据源检索（导入下拉/失焦校验用）：
     * - mode=fuzzy（默认）：spuCode/name 模糊，limit 截断，供下拉搜索；
     * - mode=exact：spuCode 精确匹配（0 或 1 条），供失焦存在性校验——精确判定不受 limit 截断影响。
     */
    @RequirePermission(GoodsPermission.SPU_READ)
    @GetMapping("/options")
    fun options(
        @RequestParam(defaultValue = "") keyword: String,
        @RequestParam(defaultValue = "fuzzy") mode: String,
        @RequestParam(defaultValue = "10") size: Int,
    ): ResponseDto<List<SpuOptionResponse>> {
        return if (mode.equals("exact", ignoreCase = true)) {
            ResponseDto.success(spuService.exactOption(keyword)?.let { listOf(it) } ?: emptyList())
        } else {
            ResponseDto.success(spuService.searchOptions(keyword, size))
        }
    }

    /** 批量存在性（在线表格整列校验用）：values 全等判定，返回每个值的存在性与名称。 */
    @RequirePermission(GoodsPermission.SPU_READ)
    @PostMapping("/options")
    fun existence(@RequestBody request: SpuExistenceRequest): ResponseDto<List<SpuExistenceResponse>> {
        return ResponseDto.success(spuService.existenceOptions(request.values))
    }

    @RequirePermission(GoodsPermission.SPU_READ)
    @GetMapping("/{id}")
    fun getById(@PathVariable id: Long): ResponseDto<SpuDetailResponse> {
        return ResponseDto.success(spuService.getSpuById(id))
    }

    @RequirePermission(GoodsPermission.SPU_READ)
    @GetMapping("/code/{spuCode}")
    fun getByCode(@PathVariable spuCode: String): ResponseDto<SpuResponse> {
        return ResponseDto.success(spuService.getSpuByCode(spuCode))
    }

    @RequirePermission(GoodsPermission.SPU_WRITE)
    @PutMapping("/code/{spuCode}")
    fun updateByCode(
        @PathVariable spuCode: String,
        @Valid @RequestBody request: UpdateSpuRequest
    ): ResponseDto<SpuResponse> {
        return ResponseDto.success(spuService.updateSpuByCode(spuCode, request))
    }

    @RequirePermission(GoodsPermission.SPU_READ)
    @GetMapping
    fun list(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
    ): ResponseDto<PageResponse<SpuResponse>> {
        return ResponseDto.success(spuService.listSpus(PageRequest.of(page, size)))
    }

    @RequirePermission(GoodsPermission.SPU_WRITE)
    @PutMapping("/{id}/status")
    fun updateStatus(@PathVariable id: Long, @RequestBody body: Map<String, Int>): ResponseDto<SpuResponse> {
        val status = body["status"] ?: 0
        return ResponseDto.success(spuService.updateStatus(id, status))
    }

}
