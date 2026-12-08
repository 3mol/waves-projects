package cc.miaooo.waves.inventory.service

import org.springframework.stereotype.Component

interface SellableQtyStrategy {
    fun calculate(baseQty: Int, safetyStock: Int): Int
}

@Component
class DirectSkuSellableQtyStrategy : SellableQtyStrategy {
    override fun calculate(baseQty: Int, safetyStock: Int): Int =
        maxOf(0, baseQty - maxOf(0, safetyStock))
}
