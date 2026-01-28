package cc.miaooo.waves.goods.service

import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.goods.dto.CreateGoodsRequest
import cc.miaooo.waves.goods.dto.GoodsResponse
import cc.miaooo.waves.goods.entity.Goods
import org.springframework.stereotype.Service
import java.math.BigDecimal
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

@Service
class GoodsService {

    private val goodsMap = ConcurrentHashMap<Long, Goods>()
    private val idGenerator = AtomicLong(1)

    fun createGoods(request: CreateGoodsRequest): GoodsResponse {
        val goods = Goods().apply {
            id = idGenerator.getAndIncrement()
            name = request.name
            description = request.description
            price = request.price
            stock = request.stock
            status = 1
        }
        goodsMap[goods.id!!] = goods
        return toResponse(goods)
    }

    fun getGoodsById(id: Long): GoodsResponse {
        val goods = goodsMap[id] ?: throw BusinessException(
            BusinessException.GOODS_NOT_FOUND,
            "商品不存在: $id"
        )
        return toResponse(goods)
    }

    fun listGoods(): List<GoodsResponse> {
        return goodsMap.values.map { toResponse(it) }
    }

    fun reduceStock(id: Long, quantity: Int) {
        val goods = goodsMap[id] ?: throw BusinessException(
            BusinessException.GOODS_NOT_FOUND,
            "商品不存在: $id"
        )
        if (goods.stock < quantity) {
            throw BusinessException(
                BusinessException.INSUFFICIENT_STOCK,
                "库存不足，商品: ${goods.name}, 剩余: ${goods.stock}, 需要: $quantity"
            )
        }
        goods.stock -= quantity
    }

    fun addStock(id: Long, quantity: Int) {
        val goods = goodsMap[id] ?: throw BusinessException(
            BusinessException.GOODS_NOT_FOUND,
            "商品不存在: $id"
        )
        goods.stock += quantity
    }

    private fun toResponse(goods: Goods): GoodsResponse {
        return GoodsResponse(
            id = goods.id!!,
            name = goods.name,
            description = goods.description,
            price = goods.price,
            stock = goods.stock,
            status = goods.status
        )
    }
}
