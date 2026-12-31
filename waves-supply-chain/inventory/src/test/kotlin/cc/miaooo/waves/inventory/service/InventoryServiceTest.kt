package cc.miaooo.waves.inventory.service

import cc.miaooo.waves.common.enum.InventoryQtyType
import cc.miaooo.waves.common.enum.InventoryTxType
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.inventory.repository.InMemoryInventoryRepository
import cc.miaooo.waves.inventory.repository.InMemoryInventoryTransactionRepository
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

/**
 * #73 InventoryService 四量不变式单测：可用/锁定/在途/不可用的加减边界、
 * 负库存防线（余额不足即拒绝且状态零变更）、按 (warehouseCode, skuCode)
 * 语义键存取与隔离、流水的 before/after 完整性。
 */
@Tag("inventory")
class InventoryServiceTest {

    private lateinit var inventoryRepository: InMemoryInventoryRepository
    private lateinit var transactionRepository: InMemoryInventoryTransactionRepository
    private lateinit var service: InventoryService

    @BeforeEach
    fun setUp() {
        inventoryRepository = InMemoryInventoryRepository()
        transactionRepository = InMemoryInventoryTransactionRepository()
        service = InventoryService(inventoryRepository, transactionRepository)
    }

    private fun stock(available: Int = 0): InventoryServiceTest {
        service.inbound("WH-1", "SKU-1", available, InventoryTxType.PURCHASE_INBOUND, "IB-1", "INBOUND_ORDER")
        return this
    }

    private fun inventoryOf(wh: String = "WH-1", sku: String = "SKU-1") =
        service.find(wh, sku)!!

    @Test
    @DisplayName("inbound：可用量加法入账并写入 before/after 流水，新 (wh,sku) 自动建档")
    fun shouldIncreaseAvailableOnInbound() {
        service.inbound("WH-1", "SKU-1", 10, InventoryTxType.PURCHASE_INBOUND, "IB-1", "INBOUND_ORDER")

        val inv = inventoryOf()
        assertThat(inv.availableQty).isEqualTo(10)
        assertThat(inv.lockedQty).isZero()
        assertThat(inv.inTransitQty).isZero()
        assertThat(inv.unavailableQty).isZero()

        val tx = transactionRepository.listByWarehouseAndSku("WH-1", "SKU-1").single()
        assertThat(tx.txType).isEqualTo(InventoryTxType.PURCHASE_INBOUND)
        assertThat(tx.qtyType).isEqualTo(InventoryQtyType.AVAILABLE)
        assertThat(tx.quantity).isEqualTo(10)
        assertThat(tx.balanceBefore).isZero()
        assertThat(tx.balanceAfter).isEqualTo(10)
        assertThat(tx.referenceCode).isEqualTo("IB-1")
    }

    @Test
    @DisplayName("inbound：非正数量被入口参数校验拒绝，不建档不留流水")
    fun shouldRejectNonPositiveInboundQuantity() {
        assertThrows<IllegalArgumentException> {
            service.inbound("WH-1", "SKU-1", 0, InventoryTxType.PURCHASE_INBOUND, "IB-0", "INBOUND_ORDER")
        }

        assertThat(service.find("WH-1", "SKU-1")).isNull()
        assertThat(transactionRepository.listByWarehouseAndSku("WH-1", "SKU-1")).isEmpty()
    }

    @Test
    @DisplayName("lock：可用转锁定各记一笔流水，边界恰等可用量时成功")
    fun shouldMoveAvailableToLockedOnLock() {
        stock(available = 10)

        service.lock("WH-1", "SKU-1", 10, "OB-1", "OUTBOUND_ORDER")

        val inv = inventoryOf()
        assertThat(inv.availableQty).isZero()
        assertThat(inv.lockedQty).isEqualTo(10)

        val txs = transactionRepository.listByWarehouseAndSku("WH-1", "SKU-1")
            .filter { it.txType == InventoryTxType.ORDER_LOCK }
        assertThat(txs).hasSize(2)
        assertThat(txs.map { it.qtyType }).containsExactlyInAnyOrder(
            InventoryQtyType.AVAILABLE, InventoryQtyType.LOCKED,
        )
        assertThat(txs.single { it.qtyType == InventoryQtyType.AVAILABLE }.quantity).isEqualTo(-10)
        assertThat(txs.single { it.qtyType == InventoryQtyType.LOCKED }.quantity).isEqualTo(10)
    }

    @Test
    @DisplayName("lock：超过可用量时拒绝 5004，可用/锁定状态零变更（负库存防线）")
    fun shouldRejectLockBeyondAvailableWithoutSideEffect() {
        stock(available = 5)

        val e = assertThrows<BusinessException> {
            service.lock("WH-1", "SKU-1", 6, "OB-1", "OUTBOUND_ORDER")
        }
        assertEquals(BusinessException.INSUFFICIENT_AVAILABLE, e.code)

        val inv = inventoryOf()
        assertThat(inv.availableQty).isEqualTo(5)
        assertThat(inv.lockedQty).isZero()
        // 拒绝发生在变更前：除入库流水外无锁定流水
        assertThat(
            transactionRepository.listByWarehouseAndSku("WH-1", "SKU-1")
                .filter { it.txType == InventoryTxType.ORDER_LOCK },
        ).isEmpty()
    }

    @Test
    @DisplayName("unlock：锁定转回可用，记录不存在或锁定不足时拒绝 5005")
    fun shouldMoveLockedBackToAvailableOnUnlock() {
        stock(available = 10)
        service.lock("WH-1", "SKU-1", 4, "OB-1", "OUTBOUND_ORDER")

        service.unlock("WH-1", "SKU-1", 4, "OB-1", "OUTBOUND_ORDER")

        val inv = inventoryOf()
        assertThat(inv.lockedQty).isZero()
        assertThat(inv.availableQty).isEqualTo(10)

        // 记录不存在
        val e1 = assertThrows<BusinessException> {
            service.unlock("WH-404", "SKU-1", 1, "OB-X", "OUTBOUND_ORDER")
        }
        assertEquals(BusinessException.INSUFFICIENT_LOCKED, e1.code)

        // 锁定量不足
        val e2 = assertThrows<BusinessException> {
            service.unlock("WH-1", "SKU-1", 1, "OB-1", "OUTBOUND_ORDER")
        }
        assertEquals(BusinessException.INSUFFICIENT_LOCKED, e2.code)
        assertThat(inventoryOf().availableQty).isEqualTo(10)
    }

    @Test
    @DisplayName("outboundFromLocked：从锁定桶扣减，锁定不足拒绝 5005")
    fun shouldDeductLockedOnOutboundFromLocked() {
        stock(available = 10)
        service.lock("WH-1", "SKU-1", 7, "OB-1", "OUTBOUND_ORDER")

        service.outboundFromLocked("WH-1", "SKU-1", 7, InventoryTxType.ORDER_OUTBOUND, "OB-1", "OUTBOUND_ORDER")

        val inv = inventoryOf()
        assertThat(inv.lockedQty).isZero()
        assertThat(inv.availableQty).isEqualTo(3)

        val e = assertThrows<BusinessException> {
            service.outboundFromLocked("WH-1", "SKU-1", 1, InventoryTxType.ORDER_OUTBOUND, "OB-1", "OUTBOUND_ORDER")
        }
        assertEquals(BusinessException.INSUFFICIENT_LOCKED, e.code)
    }

    @Test
    @DisplayName("outboundFromAvailable：从可用桶扣减，可用不足拒绝 5004 且新档自动建")
    fun shouldDeductAvailableOnOutboundFromAvailable() {
        stock(available = 8)

        service.outboundFromAvailable("WH-1", "SKU-1", 8, InventoryTxType.TRANSFER_OUT, "OB-1", "OUTBOUND_ORDER")
        assertThat(inventoryOf().availableQty).isZero()

        val e = assertThrows<BusinessException> {
            service.outboundFromAvailable("WH-1", "SKU-1", 1, InventoryTxType.TRANSFER_OUT, "OB-1", "OUTBOUND_ORDER")
        }
        assertEquals(BusinessException.INSUFFICIENT_AVAILABLE, e.code)

        // 无档案的 (wh,sku)：自动建档后按余额 0 拒绝，不落负数
        val e2 = assertThrows<BusinessException> {
            service.outboundFromAvailable("WH-2", "SKU-2", 1, InventoryTxType.TRANSFER_OUT, "OB-2", "OUTBOUND_ORDER")
        }
        assertEquals(BusinessException.INSUFFICIENT_AVAILABLE, e2.code)
        assertThat(service.find("WH-2", "SKU-2")!!.availableQty).isZero()
    }

    @Test
    @DisplayName("inTransit/inboundFromInTransit：在途入账与回转可用，在途不足拒绝 5021")
    fun shouldTrackInTransitAndConvertBackToAvailable() {
        service.inTransit("WH-DST", "SKU-1", 6, "TF-1", "TRANSFER")
        assertThat(inventoryOf("WH-DST", "SKU-1").inTransitQty).isEqualTo(6)

        service.inboundFromInTransit("WH-DST", "SKU-1", 6, "TF-1", "TRANSFER")
        val inv = inventoryOf("WH-DST", "SKU-1")
        assertThat(inv.inTransitQty).isZero()
        assertThat(inv.availableQty).isEqualTo(6)

        val e1 = assertThrows<BusinessException> {
            service.inboundFromInTransit("WH-DST", "SKU-1", 1, "TF-1", "TRANSFER")
        }
        assertEquals(BusinessException.INSUFFICIENT_IN_TRANSIT, e1.code)

        val e2 = assertThrows<BusinessException> {
            service.inboundFromInTransit("WH-404", "SKU-404", 1, "TF-1", "TRANSFER")
        }
        assertEquals(BusinessException.INSUFFICIENT_IN_TRANSIT, e2.code)
    }

    @Test
    @DisplayName("qualityHold/qualityRelease：可用与不可用互转，不可用不足拒绝 5006")
    fun shouldMoveBetweenAvailableAndUnavailableForQuality() {
        stock(available = 9)

        service.qualityHold("WH-1", "SKU-1", 4, "QC-1", "QUALITY")
        val inv = inventoryOf()
        assertThat(inv.availableQty).isEqualTo(5)
        assertThat(inv.unavailableQty).isEqualTo(4)

        service.qualityRelease("WH-1", "SKU-1", 4, "QC-1", "QUALITY")
        assertThat(inventoryOf().availableQty).isEqualTo(9)
        assertThat(inventoryOf().unavailableQty).isZero()

        val e = assertThrows<BusinessException> {
            service.qualityRelease("WH-1", "SKU-1", 1, "QC-1", "QUALITY")
        }
        assertEquals(BusinessException.INSUFFICIENT_UNAVAILABLE, e.code)
    }

    @Test
    @DisplayName("qualityHold：超过可用量拒绝 5004，两桶状态零变更")
    fun shouldRejectQualityHoldBeyondAvailable() {
        stock(available = 3)

        val e = assertThrows<BusinessException> {
            service.qualityHold("WH-1", "SKU-1", 4, "QC-1", "QUALITY")
        }
        assertEquals(BusinessException.INSUFFICIENT_AVAILABLE, e.code)

        val inv = inventoryOf()
        assertThat(inv.availableQty).isEqualTo(3)
        assertThat(inv.unavailableQty).isZero()
    }

    @Test
    @DisplayName("adjust：四个量桶均支持正负调整，调整后余额为负拒绝 5011")
    fun shouldAdjustAllFourBucketsAndRejectNegativeBalance() {
        stock(available = 5)

        service.adjust("WH-1", "SKU-1", InventoryQtyType.AVAILABLE, +3, "ADJ-1", "MANUAL")
        assertThat(inventoryOf().availableQty).isEqualTo(8)

        service.adjust("WH-1", "SKU-1", InventoryQtyType.AVAILABLE, -8, "ADJ-2", "MANUAL")
        assertThat(inventoryOf().availableQty).isZero()

        service.adjust("WH-1", "SKU-1", InventoryQtyType.LOCKED, +2, "ADJ-3", "MANUAL")
        assertThat(inventoryOf().lockedQty).isEqualTo(2)

        service.adjust("WH-1", "SKU-1", InventoryQtyType.IN_TRANSIT, +7, "ADJ-4", "MANUAL")
        assertThat(inventoryOf().inTransitQty).isEqualTo(7)

        service.adjust("WH-1", "SKU-1", InventoryQtyType.UNAVAILABLE, +1, "ADJ-5", "MANUAL")
        assertThat(inventoryOf().unavailableQty).isEqualTo(1)

        // 负余额防线：LOCKED 当前 2，调整 -3 被拒绝
        val e = assertThrows<BusinessException> {
            service.adjust("WH-1", "SKU-1", InventoryQtyType.LOCKED, -3, "ADJ-6", "MANUAL")
        }
        assertEquals(BusinessException.ADJUSTMENT_FAILED, e.code)
        assertThat(inventoryOf().lockedQty).isEqualTo(2)

        // delta 为 0 无意义，入口即拒绝
        assertThrows<IllegalArgumentException> {
            service.adjust("WH-1", "SKU-1", InventoryQtyType.AVAILABLE, 0, "ADJ-7", "MANUAL")
        }
    }

    @Test
    @DisplayName("语义键隔离：同 SKU 跨仓、同仓跨 SKU 的量互不串扰")
    fun shouldIsolateBalancesByWarehouseAndSkuKey() {
        stock(available = 10)
        service.inbound("WH-2", "SKU-1", 20, InventoryTxType.PURCHASE_INBOUND, "IB-2", "INBOUND_ORDER")
        service.inbound("WH-1", "SKU-2", 30, InventoryTxType.PURCHASE_INBOUND, "IB-3", "INBOUND_ORDER")

        service.lock("WH-1", "SKU-1", 10, "OB-1", "OUTBOUND_ORDER")

        assertThat(inventoryOf("WH-1", "SKU-1").availableQty).isZero()
        assertThat(inventoryOf("WH-1", "SKU-1").lockedQty).isEqualTo(10)
        assertThat(inventoryOf("WH-2", "SKU-1").availableQty).isEqualTo(20)
        assertThat(inventoryOf("WH-2", "SKU-1").lockedQty).isZero()
        assertThat(inventoryOf("WH-1", "SKU-2").availableQty).isEqualTo(30)

        // 按仓库 / 按 SKU 维度查询
        assertThat(service.listByWarehouse("WH-1").map { it.skuCode }).containsExactlyInAnyOrder("SKU-1", "SKU-2")
        assertThat(service.listBySku("SKU-1").map { it.warehouseCode }).containsExactlyInAnyOrder("WH-1", "WH-2")

        // WH-2 只有 20，锁 21 被拒——证明读的是本仓余额而非全局合并
        val e = assertThrows<BusinessException> {
            service.lock("WH-2", "SKU-1", 21, "OB-2", "OUTBOUND_ORDER")
        }
        assertEquals(BusinessException.INSUFFICIENT_AVAILABLE, e.code)
    }

    @Test
    @DisplayName("getOrCreate 双检建档：两次入库同一语义键只建一条库存记录")
    fun shouldCreateSingleRecordForSameKey() {
        service.inbound("WH-1", "SKU-1", 5, InventoryTxType.PURCHASE_INBOUND, "IB-1", "INBOUND_ORDER")
        service.inbound("WH-1", "SKU-1", 5, InventoryTxType.RETURN_INBOUND, "IB-2", "INBOUND_ORDER")

        assertThat(inventoryRepository.findAll()).hasSize(1)
        assertThat(inventoryOf().availableQty).isEqualTo(10)
    }

    @Test
    @DisplayName("listTransactions：按仓库/SKU 过滤流水，空白条件视为不限")
    fun shouldFilterTransactionsByWarehouseAndSku() {
        stock(available = 10)
        service.inbound("WH-2", "SKU-2", 3, InventoryTxType.PURCHASE_INBOUND, "IB-2", "INBOUND_ORDER")

        assertThat(service.listTransactions("WH-1", null)).hasSize(1)
        assertThat(service.listTransactions(null, "SKU-2")).hasSize(1)
        assertThat(service.listTransactions("WH-1", "SKU-1")).hasSize(1)
        assertThat(service.listTransactions(null, null)).hasSize(2)
        assertThat(service.listTransactions(" ", " ")).hasSize(2)
    }

    @Test
    @DisplayName("list：全量与分页查询返回仓储内容")
    fun shouldListInventories() {
        stock(available = 10)

        val all = service.list()
        assertThat(all).hasSize(1)
        val paged = service.list(org.springframework.data.domain.PageRequest.of(0, 10))
        assertThat(paged.totalElements).isEqualTo(1)
        assertThat(paged.content.single().availableQty).isEqualTo(10)
    }
}
