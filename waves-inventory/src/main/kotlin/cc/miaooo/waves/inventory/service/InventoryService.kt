package cc.miaooo.waves.inventory.service

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.enum.InventoryQtyType
import cc.miaooo.waves.common.enum.InventoryTxType
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.common.event.InventoryAvailableChanged
import cc.miaooo.waves.common.event.InventoryAvailableChangedPayload
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.inventory.entity.Inventory
import cc.miaooo.waves.inventory.entity.InventoryTransaction
import cc.miaooo.waves.inventory.repository.InventoryRepository
import cc.miaooo.waves.inventory.repository.InventoryTransactionRepository
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager

@Service
@Transactional
class InventoryService @Autowired constructor(
    private val inventoryRepository: InventoryRepository,
    private val transactionRepository: InventoryTransactionRepository,
    private val eventPublisher: EventPublisher? = null,
    private val inventoryCostCommandHandler: InventoryCostCommandHandler? = null,
) {

    private val log = LoggerFactory.getLogger(javaClass)

    fun list(): List<Inventory> = inventoryRepository.findAll()

    fun list(pageable: Pageable): Page<Inventory> = inventoryRepository.findAll(pageable)

    fun find(warehouseCode: String, skuCode: String): Inventory? =
        inventoryRepository.findByKey(warehouseCode, skuCode)

    fun listByWarehouse(warehouseCode: String): List<Inventory> =
        inventoryRepository.listByWarehouse(warehouseCode)

    fun listBySku(skuCode: String): List<Inventory> =
        inventoryRepository.listBySku(skuCode)

    fun listTransactions(warehouseCode: String?, skuCode: String?): List<InventoryTransaction> =
        transactionRepository.listByWarehouseAndSku(warehouseCode, skuCode)

    fun listTransactions(
        warehouseCode: String?,
        skuCode: String?,
        pageable: Pageable,
    ): Page<InventoryTransaction> =
        transactionRepository.findByWarehouseAndSku(
            warehouseCode?.takeIf { it.isNotBlank() },
            skuCode?.takeIf { it.isNotBlank() },
            pageable,
        )

    fun listTransactions(pageable: Pageable): Page<InventoryTransaction> =
        transactionRepository.findAll(pageable)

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
        if (qtyType == InventoryQtyType.AVAILABLE && delta != 0 && referenceType != "OUTBOUND_ORDER_ROLLBACK") {
            inventoryCostCommandHandler?.recordAdjustmentCost(
                warehouseCode = warehouseCode,
                skuCode = skuCode,
                delta = delta,
                referenceCode = referenceCode,
                referenceType = referenceType,
            )
        }
    }

    private fun getOrCreate(warehouseCode: String, skuCode: String): Inventory {
        inventoryRepository.findByKey(warehouseCode, skuCode)?.let { return it }
        synchronized(this) {
            // 双检：防止并发首次创建产生两条记录
            inventoryRepository.findByKey(warehouseCode, skuCode)?.let { return it }
            val inv = Inventory().apply {
                this.warehouseCode = warehouseCode
                this.skuCode = skuCode
            }
            inventoryRepository.save(inv)
            return inv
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
        transactionRepository.save(tx)
        if (qtyType == InventoryQtyType.AVAILABLE && eventPublisher != null) {
            publishAvailableChanged(
                warehouseCode = inv.warehouseCode,
                skuCode = inv.skuCode,
                txType = txType,
                availableBefore = balanceBefore,
                availableAfter = balanceAfter,
                referenceCode = referenceCode,
                referenceType = referenceType,
            )
        }
    }

    private fun publishAvailableChanged(
        warehouseCode: String,
        skuCode: String,
        txType: InventoryTxType,
        availableBefore: Int,
        availableAfter: Int,
        referenceCode: String,
        referenceType: String,
    ) {
        val publisher = eventPublisher ?: return
        val event = InventoryAvailableChanged(
            aggregateId = skuCode,
            payload = InventoryAvailableChangedPayload(
                warehouseCode = warehouseCode,
                skuCode = skuCode,
                txType = txType,
                availableBefore = availableBefore,
                availableAfter = availableAfter,
                referenceCode = referenceCode,
                referenceType = referenceType,
            ),
        )
        if (publisher.isTransactional) {
            publisher.publish(event)
            return
        }
        val publish: () -> Unit = {
            runCatching { publisher.publish(event) }
                .onFailure { log.warn("发布库存可用变动事件失败 sku={}, ref={}: {}", skuCode, referenceCode, it.message) }
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(
                object : TransactionSynchronization {
                    override fun afterCommit() {
                        publish()
                    }
                },
            )
        } else {
            publish()
        }
    }
}
