package cc.miaooo.waves.inventory.service

import cc.miaooo.waves.common.enum.InventoryQtyType
import cc.miaooo.waves.common.enum.InventoryTxType
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.inventory.entity.Inventory
import cc.miaooo.waves.inventory.entity.InventoryTransaction
import org.springframework.stereotype.Service
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

@Service
class InventoryService {

    private val inventoryMap = ConcurrentHashMap<String, Inventory>()
    private val transactionMap = ConcurrentHashMap<Long, InventoryTransaction>()
    private val txIdGenerator = AtomicLong(1)

    fun list(): List<Inventory> = inventoryMap.values.toList()

    fun find(warehouseCode: String, skuCode: String): Inventory? =
        inventoryMap[key(warehouseCode, skuCode)]

    fun listByWarehouse(warehouseCode: String): List<Inventory> =
        inventoryMap.values.filter { it.warehouseCode == warehouseCode }

    fun listBySku(skuCode: String): List<Inventory> =
        inventoryMap.values.filter { it.skuCode == skuCode }

    fun listTransactions(warehouseCode: String?, skuCode: String?): List<InventoryTransaction> {
        return transactionMap.values
            .filter { tx ->
                (warehouseCode == null || tx.warehouseCode == warehouseCode) &&
                (skuCode == null || tx.skuCode == skuCode)
            }
            .sortedByDescending { it.id }
    }

    /**
     * 入库：available += N（所有入库类型共用）
     */
    fun inbound(
        warehouseCode: String,
        skuCode: String,
        quantity: Int,
        txType: InventoryTxType,
        referenceCode: String,
        referenceType: String
    ) {
        require(quantity > 0) { "quantity must be positive" }
        val inv = getOrCreate(warehouseCode, skuCode)
        synchronized(inv) {
            val before = inv.availableQty
            inv.availableQty += quantity
            recordTransaction(
                inv, txType, InventoryQtyType.AVAILABLE, quantity,
                before, inv.availableQty, referenceCode, referenceType
            )
        }
    }

    /**
     * 锁定：available -= N, locked += N
     */
    fun lock(
        warehouseCode: String,
        skuCode: String,
        quantity: Int,
        referenceCode: String,
        referenceType: String
    ) {
        require(quantity > 0) { "quantity must be positive" }
        val inv = getOrCreate(warehouseCode, skuCode)
        synchronized(inv) {
            if (inv.availableQty < quantity) {
                throw BusinessException(
                    BusinessException.INSUFFICIENT_AVAILABLE,
                    "可用库存不足: WH=$warehouseCode, SKU=$skuCode, 需要=$quantity, 当前=${inv.availableQty}"
                )
            }
            val beforeAvailable = inv.availableQty
            inv.availableQty -= quantity
            val beforeLocked = inv.lockedQty
            inv.lockedQty += quantity
            recordTransaction(
                inv, InventoryTxType.ORDER_LOCK, InventoryQtyType.AVAILABLE, -quantity,
                beforeAvailable, inv.availableQty, referenceCode, referenceType
            )
            recordTransaction(
                inv, InventoryTxType.ORDER_LOCK, InventoryQtyType.LOCKED, quantity,
                beforeLocked, inv.lockedQty, referenceCode, referenceType
            )
        }
    }

    /**
     * 解锁：locked -= N, available += N
     */
    fun unlock(
        warehouseCode: String,
        skuCode: String,
        quantity: Int,
        referenceCode: String,
        referenceType: String
    ) {
        require(quantity > 0) { "quantity must be positive" }
        val inv = find(warehouseCode, skuCode)
            ?: throw BusinessException(
                BusinessException.INSUFFICIENT_LOCKED,
                "库存记录不存在: WH=$warehouseCode, SKU=$skuCode"
            )
        synchronized(inv) {
            if (inv.lockedQty < quantity) {
                throw BusinessException(
                    BusinessException.INSUFFICIENT_LOCKED,
                    "待发库存不足: WH=$warehouseCode, SKU=$skuCode, 需要=$quantity, 当前=${inv.lockedQty}"
                )
            }
            val beforeLocked = inv.lockedQty
            inv.lockedQty -= quantity
            val beforeAvailable = inv.availableQty
            inv.availableQty += quantity
            recordTransaction(
                inv, InventoryTxType.ORDER_UNLOCK, InventoryQtyType.LOCKED, -quantity,
                beforeLocked, inv.lockedQty, referenceCode, referenceType
            )
            recordTransaction(
                inv, InventoryTxType.ORDER_UNLOCK, InventoryQtyType.AVAILABLE, quantity,
                beforeAvailable, inv.availableQty, referenceCode, referenceType
            )
        }
    }

    /**
     * 出库扣减 locked（订单确认时用）
     */
    fun outboundFromLocked(
        warehouseCode: String,
        skuCode: String,
        quantity: Int,
        txType: InventoryTxType,
        referenceCode: String,
        referenceType: String
    ) {
        require(quantity > 0) { "quantity must be positive" }
        val inv = find(warehouseCode, skuCode)
            ?: throw BusinessException(
                BusinessException.INSUFFICIENT_LOCKED,
                "库存记录不存在: WH=$warehouseCode, SKU=$skuCode"
            )
        synchronized(inv) {
            if (inv.lockedQty < quantity) {
                throw BusinessException(
                    BusinessException.INSUFFICIENT_LOCKED,
                    "待发库存不足: WH=$warehouseCode, SKU=$skuCode, 需要=$quantity, 当前=${inv.lockedQty}"
                )
            }
            val before = inv.lockedQty
            inv.lockedQty -= quantity
            recordTransaction(
                inv, txType, InventoryQtyType.LOCKED, -quantity,
                before, inv.lockedQty, referenceCode, referenceType
            )
        }
    }

    /**
     * 出库扣减 available（采购退货/手动/调拨确认时用）
     */
    fun outboundFromAvailable(
        warehouseCode: String,
        skuCode: String,
        quantity: Int,
        txType: InventoryTxType,
        referenceCode: String,
        referenceType: String
    ) {
        require(quantity > 0) { "quantity must be positive" }
        val inv = getOrCreate(warehouseCode, skuCode)
        synchronized(inv) {
            if (inv.availableQty < quantity) {
                throw BusinessException(
                    BusinessException.INSUFFICIENT_AVAILABLE,
                    "可用库存不足: WH=$warehouseCode, SKU=$skuCode, 需要=$quantity, 当前=${inv.availableQty}"
                )
            }
            val before = inv.availableQty
            inv.availableQty -= quantity
            recordTransaction(
                inv, txType, InventoryQtyType.AVAILABLE, -quantity,
                before, inv.availableQty, referenceCode, referenceType
            )
        }
    }

    /**
     * 记在途：inTransit += N（调拨发货时目标仓记一笔在途）
     */
    fun inTransit(
        warehouseCode: String,
        skuCode: String,
        quantity: Int,
        referenceCode: String,
        referenceType: String
    ) {
        require(quantity > 0) { "quantity must be positive" }
        val inv = getOrCreate(warehouseCode, skuCode)
        synchronized(inv) {
            val before = inv.inTransitQty
            inv.inTransitQty += quantity
            recordTransaction(
                inv, InventoryTxType.TRANSFER_IN_TRANSIT, InventoryQtyType.IN_TRANSIT, quantity,
                before, inv.inTransitQty, referenceCode, referenceType
            )
        }
    }

    /**
     * 从在途入库：inTransit -= N, available += N（调拨签收时目标仓回写）
     */
    fun inboundFromInTransit(
        warehouseCode: String,
        skuCode: String,
        quantity: Int,
        referenceCode: String,
        referenceType: String
    ) {
        require(quantity > 0) { "quantity must be positive" }
        val inv = find(warehouseCode, skuCode)
            ?: throw BusinessException(
                BusinessException.INSUFFICIENT_IN_TRANSIT,
                "库存记录不存在: WH=$warehouseCode, SKU=$skuCode"
            )
        synchronized(inv) {
            if (inv.inTransitQty < quantity) {
                throw BusinessException(
                    BusinessException.INSUFFICIENT_IN_TRANSIT,
                    "在途库存不足: WH=$warehouseCode, SKU=$skuCode, 需要=$quantity, 当前=${inv.inTransitQty}"
                )
            }
            val beforeInTransit = inv.inTransitQty
            inv.inTransitQty -= quantity
            val beforeAvailable = inv.availableQty
            inv.availableQty += quantity
            recordTransaction(
                inv, InventoryTxType.TRANSFER_IN, InventoryQtyType.IN_TRANSIT, -quantity,
                beforeInTransit, inv.inTransitQty, referenceCode, referenceType
            )
            recordTransaction(
                inv, InventoryTxType.TRANSFER_IN, InventoryQtyType.AVAILABLE, quantity,
                beforeAvailable, inv.availableQty, referenceCode, referenceType
            )
        }
    }

    fun qualityHold(
        warehouseCode: String,
        skuCode: String,
        quantity: Int,
        referenceCode: String,
        referenceType: String
    ) {
        require(quantity > 0) { "quantity must be positive" }
        val inv = getOrCreate(warehouseCode, skuCode)
        synchronized(inv) {
            if (inv.availableQty < quantity) {
                throw BusinessException(
                    BusinessException.INSUFFICIENT_AVAILABLE,
                    "可用库存不足: WH=$warehouseCode, SKU=$skuCode, 需要=$quantity, 当前=${inv.availableQty}"
                )
            }
            val beforeAvailable = inv.availableQty
            inv.availableQty -= quantity
            val beforeUnavailable = inv.unavailableQty
            inv.unavailableQty += quantity
            recordTransaction(
                inv, InventoryTxType.QUALITY_HOLD, InventoryQtyType.AVAILABLE, -quantity,
                beforeAvailable, inv.availableQty, referenceCode, referenceType
            )
            recordTransaction(
                inv, InventoryTxType.QUALITY_HOLD, InventoryQtyType.UNAVAILABLE, quantity,
                beforeUnavailable, inv.unavailableQty, referenceCode, referenceType
            )
        }
    }

    fun qualityRelease(
        warehouseCode: String,
        skuCode: String,
        quantity: Int,
        referenceCode: String,
        referenceType: String
    ) {
        require(quantity > 0) { "quantity must be positive" }
        val inv = find(warehouseCode, skuCode)
            ?: throw BusinessException(
                BusinessException.INSUFFICIENT_UNAVAILABLE,
                "库存记录不存在: WH=$warehouseCode, SKU=$skuCode"
            )
        synchronized(inv) {
            if (inv.unavailableQty < quantity) {
                throw BusinessException(
                    BusinessException.INSUFFICIENT_UNAVAILABLE,
                    "不可用库存不足: WH=$warehouseCode, SKU=$skuCode, 需要=$quantity, 当前=${inv.unavailableQty}"
                )
            }
            val beforeUnavailable = inv.unavailableQty
            inv.unavailableQty -= quantity
            val beforeAvailable = inv.availableQty
            inv.availableQty += quantity
            recordTransaction(
                inv, InventoryTxType.QUALITY_RELEASE, InventoryQtyType.UNAVAILABLE, -quantity,
                beforeUnavailable, inv.unavailableQty, referenceCode, referenceType
            )
            recordTransaction(
                inv, InventoryTxType.QUALITY_RELEASE, InventoryQtyType.AVAILABLE, quantity,
                beforeAvailable, inv.availableQty, referenceCode, referenceType
            )
        }
    }

    fun adjust(
        warehouseCode: String,
        skuCode: String,
        qtyType: InventoryQtyType,
        delta: Int,
        referenceCode: String,
        referenceType: String
    ) {
        require(delta != 0) { "delta must be non-zero" }
        val inv = getOrCreate(warehouseCode, skuCode)
        synchronized(inv) {
            val before = when (qtyType) {
                InventoryQtyType.AVAILABLE -> inv.availableQty
                InventoryQtyType.LOCKED -> inv.lockedQty
                InventoryQtyType.IN_TRANSIT -> inv.inTransitQty
                InventoryQtyType.UNAVAILABLE -> inv.unavailableQty
            }
            val after = before + delta
            if (after < 0) {
                throw BusinessException(
                    BusinessException.ADJUSTMENT_FAILED,
                    "调整后余额为负: WH=$warehouseCode, SKU=$skuCode, 类型=$qtyType, 当前=$before, 调整=$delta"
                )
            }
            when (qtyType) {
                InventoryQtyType.AVAILABLE -> inv.availableQty = after
                InventoryQtyType.LOCKED -> inv.lockedQty = after
                InventoryQtyType.IN_TRANSIT -> inv.inTransitQty = after
                InventoryQtyType.UNAVAILABLE -> inv.unavailableQty = after
            }
            recordTransaction(
                inv, InventoryTxType.ADJUSTMENT, qtyType, delta,
                before, after, referenceCode, referenceType
            )
        }
    }

    private fun getOrCreate(warehouseCode: String, skuCode: String): Inventory {
        return inventoryMap.computeIfAbsent(key(warehouseCode, skuCode)) {
            Inventory().apply {
                this.warehouseCode = warehouseCode
                this.skuCode = skuCode
            }
        }
    }

    private fun recordTransaction(
        inv: Inventory,
        txType: InventoryTxType,
        qtyType: InventoryQtyType,
        quantity: Int,
        balanceBefore: Int,
        balanceAfter: Int,
        referenceCode: String,
        referenceType: String
    ) {
        val tx = InventoryTransaction().apply {
            id = txIdGenerator.getAndIncrement()
            this.warehouseCode = inv.warehouseCode
            this.skuCode = inv.skuCode
            this.txType = txType
            this.qtyType = qtyType
            this.quantity = quantity
            this.balanceBefore = balanceBefore
            this.balanceAfter = balanceAfter
            this.referenceCode = referenceCode
            this.referenceType = referenceType
        }
        transactionMap[tx.id!!] = tx
    }

    private fun key(warehouseCode: String, skuCode: String) = "$warehouseCode|$skuCode"
}
