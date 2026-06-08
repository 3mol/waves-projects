package cc.miaooo.waves.goods.controller

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.goods.dto.CreateSpuRequest
import cc.miaooo.waves.goods.dto.SpuResponse
import cc.miaooo.waves.goods.dto.SpuDetailResponse
import cc.miaooo.waves.goods.service.SpuService
import jakarta.validation.Valid
import org.springframework.web.bind.annotation.*

@RestController
@RequestMapping("/api/spu")
class SpuController(private val spuService: SpuService) {

    @PostMapping
    fun create(@Valid @RequestBody request: CreateSpuRequest): ResponseDto<SpuResponse> {
        return ResponseDto.success(spuService.createSpu(request))
    }

    @GetMapping("/{id}")
    fun getById(@PathVariable id: Long): ResponseDto<SpuDetailResponse> {
        return ResponseDto.success(spuService.getSpuById(id))
    }

    @GetMapping
    fun list(): ResponseDto<List<SpuResponse>> {
        return ResponseDto.success(spuService.listSpus())
    }

    @PutMapping("/{id}/status")
    fun updateStatus(@PathVariable id: Long, @RequestBody body: Map<String, Int>): ResponseDto<SpuResponse> {
        val status = body["status"] ?: 0
        return ResponseDto.success(spuService.updateStatus(id, status))
    }

}
