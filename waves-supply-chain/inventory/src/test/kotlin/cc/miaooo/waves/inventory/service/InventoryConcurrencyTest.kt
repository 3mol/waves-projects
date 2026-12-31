package cc.miaooo.waves.inventory.service

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.enum.InventoryQtyType
import cc.miaooo.waves.common.enum.InventoryTxType
import cc.miaooo.waves.common.enum.OutboundOrderStatus
import cc.miaooo.waves.common.enum.OutboundSourceType
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.goods.client.GoodsFeignClient
import cc.miaooo.waves.goods.client.dto.SkuClientResponse
import cc.miaooo.waves.inventory.dto.CreateOutboundOrderRequest
import cc.miaooo.waves.inventory.dto.CreateWarehouseRequest
import cc.miaooo.waves.inventory.dto.OutboundOrderItemRequest
import cc.miaooo.waves.inventory.repository.InMemoryInventoryRepository
import cc.miaooo.waves.inventory.repository.InMemoryInventoryTransactionRepository
import cc.miaooo.waves.inventory.repository.InMemoryOutboundOrderRepository
import cc.miaooo.waves.inventory.repository.InMemoryWarehouseRepository
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.Mockito.`when`
import org.mockito.junit.jupiter.MockitoExtension
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * 并发单测辅助（与 waves-order 的 ConcurrencyTestSupport 同一模式）：
 * 双栅栏让 N 个任务真正同时进入临界段，压出 check-then-act 竞态窗口。
 * 返回与任务一一对应的结果：成功为 null，失败为捕获的异常。
 */
fun runConcurrently(tasks: List<() -> Unit>): List<Throwable?> {
    val startGate = CountDownLatch(1)
    val readyGate = CountDownLatch(tasks.size)
    val doneGate = CountDownLatch(tasks.size)
    val outcomes: MutableList<Throwable?> = Collections.synchronizedList(MutableList(tasks.size) { null })
    val pool: ExecutorService = Executors.newFixedThreadPool(tasks.size)
    try {
        tasks.forEachIndexed { index, task ->
            pool.submit {
                readyGate.countDown()
                startGate.await()
                try {
                    task()
                } catch (t: Throwable) {
                    outcomes[index] = t
                } finally {
                    doneGate.countDown()
                }
            }
        }
        check(readyGate.await(5, TimeUnit.SECONDS)) { "并发任务未全部就绪" }
        startGate.countDown()
        check(doneGate.await(30, TimeUnit.SECONDS)) { "并发任务超时未完成" }
    } finally {
        pool.shutdownNow()
    }
    return outcomes.toList()
}

/**
 * #74 库存并发安全单测：
 * - 多线程并发锁库防超锁（synchronized + 锁内余额检查）
 * - 并发扣减与释放竞态下的四量守恒（locked 永不为负、总量不凭空增减）
 * - 同一出库单重复确认幂等（扣减副作用只发生一次）
 */
@Tag("inventory")
@ExtendWith(MockitoExtension::class)
class InventoryConcurrencyTest {

    @Mock private lateinit var goodsFeignClient: GoodsFeignClient

    private lateinit var inventoryRepository: InMemoryInventoryRepository
    private lateinit var transactionRepository: InMemoryInventoryTransactionRepository
    private lateinit var inventoryService: InventoryService
    private lateinit var outboundOrderService: OutboundOrderService

    @BeforeEach
    fun setUp() {
        inventoryRepository = InMemoryInventoryRepository()
        transactionRepository = InMemoryInventoryTransactionRepository()
        inventoryService = InventoryService(inventoryRepository, transactionRepository)
        val warehouseService = WarehouseService(InMemoryWarehouseRepository())
        warehouseService.create(CreateWarehouseRequest(code = "WH-1", name = "主仓"))
        outboundOrderService = OutboundOrderService(
            warehouseService,
            inventoryService,
            goodsFeignClient,
            InMemoryOutboundOrderRepository(),
            AggregateLockRegistry(),
        )
    }

    private fun stubSkus(vararg skuCodes: String) {
        `when`(goodsFeignClient.listSkus()).thenReturn(
            ResponseDto.success(skuCodes.map { SkuClientResponse(skuCode = it) }),
        )
    }

    private fun lockTxCount(): Int = transactionRepository
        .listByWarehouseAndSku("WH-1", "SKU-1")
        .count { it.txType == InventoryTxType.ORDER_LOCK }

    private fun outboundDeductedTotal(): Int = transactionRepository
        .listByWarehouseAndSku("WH-1", "SKU-1")
        .filter { it.txType == InventoryTxType.ORDER_OUTBOUND && it.qtyType == InventoryQtyType.LOCKED }
        .sumOf { -it.quantity }

    @Test
    @DisplayName("并发锁库：8 线程各锁 3、可用 10 时恰好 3 个成功，锁定总量不超过可用")
    fun shouldPreventOverLockingUnderConcurrency() {
        inventoryService.inbound("WH-1", "SKU-1", 10, InventoryTxType.PURCHASE_INBOUND, "IB-1", "INBOUND_ORDER")

        val outcomes = runConcurrently((1..8).map { { inventoryService.lock("WH-1", "SKU-1", 3, "OB-$it", "OUTBOUND_ORDER") } })

        val successes = outcomes.count { it == null }
        val insufficient = outcomes.filterIsInstance<BusinessException>()
            .filter { it.code == BusinessException.INSUFFICIENT_AVAILABLE }

        // 10 / 3 = 3 次成功后余 1，第 4 次起必然拒绝
        assertThat(successes).isEqualTo(3)
        assertThat(insufficient).hasSize(5)

        val inv = inventoryService.find("WH-1", "SKU-1")!!
        assertThat(inv.lockedQty).isEqualTo(9)
        assertThat(inv.availableQty).isEqualTo(1)
        // 每次成功锁定记 AVAILABLE/LOCKED 各一笔流水
        assertThat(lockTxCount()).isEqualTo(6)
    }

    @Test
    @DisplayName("并发扣减与释放竞态：锁定桶永不为负，可用+锁定总量守恒")
    fun shouldKeepConservationUnderConcurrentDeductAndRelease() {
        inventoryService.inbound("WH-1", "SKU-1", 10, InventoryTxType.PURCHASE_INBOUND, "IB-1", "INBOUND_ORDER")
        inventoryService.lock("WH-1", "SKU-1", 10, "OB-0", "OUTBOUND_ORDER")

        // 4 个扣减（各 2）与 2 个释放（各 3）同时竞争同一库存对象
        val tasks = buildList {
            repeat(4) { i -> add { inventoryService.outboundFromLocked("WH-1", "SKU-1", 2, InventoryTxType.ORDER_OUTBOUND, "OB-$i", "OUTBOUND_ORDER") } }
            repeat(2) { i -> add { inventoryService.unlock("WH-1", "SKU-1", 3, "OB-R$i", "OUTBOUND_ORDER") } }
        }
        val outcomes = runConcurrently(tasks)

        val inv = inventoryService.find("WH-1", "SKU-1")!!
        assertThat(inv.lockedQty).isGreaterThanOrEqualTo(0)
        assertThat(inv.availableQty).isGreaterThanOrEqualTo(0)
        // 守恒：成功扣减每次净流出 2，释放只在两桶间搬运不改总量
        val okOutbound = outcomes.subList(0, 4).count { it == null }
        assertThat(inv.availableQty + inv.lockedQty).isEqualTo(10 - 2 * okOutbound)
        // 余额不足的失败一律是 5005，不存在其他类型异常
        outcomes.filterIsInstance<BusinessException>().forEach {
            assertEquals(BusinessException.INSUFFICIENT_LOCKED, it.code)
        }
    }

    @Test
    @DisplayName("出库单重复确认（串行）：第二次被状态机拒绝，扣减不重复发生")
    fun shouldRejectDuplicateConfirmOfSameOutboundOrder() {
        stubSkus("SKU-1")
        inventoryService.inbound("WH-1", "SKU-1", 10, InventoryTxType.PURCHASE_INBOUND, "IB-1", "INBOUND_ORDER")
        outboundOrderService.create(
            CreateOutboundOrderRequest(
                outboundOrderCode = "OB-1",
                warehouseCode = "WH-1",
                sourceType = OutboundSourceType.SALES_ORDER,
                sourceCode = "SO-1",
                items = listOf(OutboundOrderItemRequest("SKU-1", 5)),
            ),
        )

        val first = outboundOrderService.confirm("OB-1")
        assertThat(first.status).isEqualTo(OutboundOrderStatus.CONFIRMED)

        val e = assertThrows<BusinessException> { outboundOrderService.confirm("OB-1") }
        assertEquals(BusinessException.OB_STATUS_INVALID, e.code)

        // 幂等：扣减总量恰为单据量 5，锁定桶清零，重复确认未再产生扣减
        assertThat(outboundDeductedTotal()).isEqualTo(5)
        val inv = inventoryService.find("WH-1", "SKU-1")!!
        assertThat(inv.lockedQty).isZero()
        assertThat(inv.availableQty).isEqualTo(5)
    }

    @Test
    @DisplayName("出库单并发重复确认：净扣减恰好一次（5），锁定不会双扣")
    fun shouldConfirmOnlyOnceUnderConcurrentDuplicateConfirm() {
        stubSkus("SKU-1")
        inventoryService.inbound("WH-1", "SKU-1", 10, InventoryTxType.PURCHASE_INBOUND, "IB-1", "INBOUND_ORDER")
        outboundOrderService.create(
            CreateOutboundOrderRequest(
                outboundOrderCode = "OB-2",
                warehouseCode = "WH-1",
                sourceType = OutboundSourceType.SALES_ORDER,
                sourceCode = "SO-2",
                items = listOf(OutboundOrderItemRequest("SKU-1", 5)),
            ),
        )

        val outcomes = runConcurrently(
            listOf(
                { outboundOrderService.confirm("OB-2") },
                { outboundOrderService.confirm("OB-2") },
            ),
        )

        val successes = outcomes.count { it == null }
        assertThat(successes).isLessThanOrEqualTo(1)

        // 无论哪个交错：净扣减恰好 5（锁内余额检查挡住第二次），锁定桶清零
        assertThat(outboundDeductedTotal()).isEqualTo(5)
        val inv = inventoryService.find("WH-1", "SKU-1")!!
        assertThat(inv.lockedQty).isZero()
        assertThat(inv.availableQty).isEqualTo(5)
        // 失败一方要么状态机拒绝、要么锁定不足——都不是数据破坏
        outcomes.filterNotNull().forEach {
            assertThat(it).isInstanceOf(BusinessException::class.java)
        }
    }

    @Test
    @DisplayName("可用桶富余时出库单并发确认：单据锁挡住双扣，净扣恰好单据量（#81）")
    fun shouldNotDoubleDeductFromAvailableBucketUnderConcurrentConfirm() {
        stubSkus("SKU-1")
        // 可用桶远大于单据需求：修复前双方都过状态检查与余额检查 → 双扣 10；
        // 修复后单据级锁串行，后到者读到 CONFIRMED 被 5013 拒绝
        inventoryService.inbound("WH-1", "SKU-1", 100, InventoryTxType.PURCHASE_INBOUND, "IB-A", "INBOUND_ORDER")
        outboundOrderService.create(
            CreateOutboundOrderRequest(
                outboundOrderCode = "OB-A",
                warehouseCode = "WH-1",
                sourceType = OutboundSourceType.PURCHASE_RETURN,
                sourceCode = "PR-A",
                items = listOf(OutboundOrderItemRequest("SKU-1", 5)),
            ),
        )

        val outcomes = runConcurrently(
            listOf(
                { outboundOrderService.confirm("OB-A") },
                { outboundOrderService.confirm("OB-A") },
            ),
        )

        assertThat(outcomes.count { it == null }).isEqualTo(1)
        val rejected = outcomes.filterIsInstance<BusinessException>()
        assertThat(rejected).hasSize(1)
        assertThat(rejected.single().code).isEqualTo(BusinessException.OB_STATUS_INVALID)

        // 净扣恰 5（双扣则为 10），可用桶 100 - 5 = 95
        val inv = inventoryService.find("WH-1", "SKU-1")!!
        assertThat(inv.availableQty).isEqualTo(95)
        assertThat(outboundOrderService.getByCode("OB-A").status).isEqualTo(OutboundOrderStatus.CONFIRMED)
    }
}
