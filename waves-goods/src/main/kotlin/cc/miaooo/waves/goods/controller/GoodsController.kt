package cc.miaooo.waves.goods.controller

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.goods.dto.AddStockRequest
import cc.miaooo.waves.goods.dto.CreateGoodsRequest
import cc.miaooo.waves.goods.dto.GoodsResponse
import cc.miaooo.waves.goods.dto.ReduceStockRequest
import cc.miaooo.waves.goods.service.GoodsService
import jakarta.validation.Valid
import org.springframework.web.bind.annotation.*

@RestController
@RequestMapping("/api/goods")
class GoodsController(private val goodsService: GoodsService) {

    @PostMapping
    fun createGoods(@Valid @RequestBody request: CreateGoodsRequest): ResponseDto<GoodsResponse> {
        return ResponseDto.success(goodsService.createGoods(request))
    }

    @GetMapping("/{id}")
    fun getGoodsById(@PathVariable id: Long): ResponseDto<GoodsResponse> {
        return ResponseDto.success(goodsService.getGoodsById(id))
    }

    @GetMapping
    fun listGoods(): ResponseDto<List<GoodsResponse>> {
        return ResponseDto.success(goodsService.listGoods())
    }

    @PostMapping("/reduce-stock")
    fun reduceStock(@Valid @RequestBody request: ReduceStockRequest): ResponseDto<Unit> {
        goodsService.reduceStock(request.goodsId, request.quantity)
        return ResponseDto.success(message = "库存扣减成功")
    }

    @PostMapping("/add-stock")
    fun addStock(@Valid @RequestBody request: AddStockRequest): ResponseDto<Unit> {
        goodsService.addStock(request.goodsId, request.quantity)
        return ResponseDto.success(message = "库存增加成功")
    }
}
