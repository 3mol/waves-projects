package cc.miaooo.waves.purchase.repository.jpa

import cc.miaooo.waves.common.enum.CostAdjustmentMode
import cc.miaooo.waves.common.enum.CostAdjustmentType
import cc.miaooo.waves.common.enum.CostAllocationMethod
import cc.miaooo.waves.common.enum.CounterpartyType
import cc.miaooo.waves.common.enum.ReceiveOrderStatus
import cc.miaooo.waves.purchase.entity.PurchaseCostCharge
import cc.miaooo.waves.purchase.entity.PurchaseOrder
import cc.miaooo.waves.purchase.entity.PurchaseOrderItem
import cc.miaooo.waves.purchase.entity.PurchaseCostChargeAllocation
import cc.miaooo.waves.purchase.entity.PurchasePriceAdjustment
import cc.miaooo.waves.purchase.entity.PurchasePriceAdjustmentItem
import cc.miaooo.waves.purchase.entity.PurchaseReturn
import cc.miaooo.waves.purchase.entity.ReceiveOrder
import cc.miaooo.waves.purchase.entity.ReceiveOrderItem
import cc.miaooo.waves.purchase.enum.PurchaseCostChargeStatus
import cc.miaooo.waves.purchase.enum.PurchasePriceAdjustmentStatus
import cc.miaooo.waves.purchase.repository.PurchaseCostChargeRepository
import cc.miaooo.waves.purchase.repository.PurchasePriceAdjustmentRepository
import cc.miaooo.waves.purchase.repository.ReceiveOrderRepository
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager
import org.springframework.data.domain.PageRequest
import org.springframework.orm.ObjectOptimisticLockingFailureException
import java.math.BigDecimal

/**
 * 采购成本仓储 JPA 适配器测试：在 H2（PostgreSQL 兼容模式）上真实执行 JPQL 与 JPA 映射，
 * 守护可空过滤条件、排序分页、级联子表与乐观锁语义。适配器按 db profile 装配，这里直接构造，
 * 使测试不依赖 db profile 也能覆盖到它。
 */
@DataJpaTest(
    properties = [
        // application.properties 默认激活 in-memory profile，这里改用独立 profile 并显式指定 H2
        "spring.profiles.active=jpa-test",
        "spring.datasource.url=jdbc:h2:mem:purchase-cost;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.flyway.enabled=false",
    ],
)
// 使用上面显式配置的 H2，不交给 Spring Boot 随机生成内嵌库
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Tag("purchase")
class JpaPurchaseCostRepositoryAdapterTest {

    @Autowired
    private lateinit var chargeInner: JpaPurchaseCostChargeRepositoryInner

    @Autowired
    private lateinit var adjustmentInner: JpaPurchasePriceAdjustmentRepositoryInner

    @Autowired
    private lateinit var receiveOrderInner: JpaReceiveOrderRepositoryInner

    @Autowired
    private lateinit var em: TestEntityManager

    private lateinit var chargeRepository: PurchaseCostChargeRepository
    private lateinit var adjustmentRepository: PurchasePriceAdjustmentRepository
    private lateinit var receiveOrderRepository: ReceiveOrderRepository

    @BeforeEach
    fun setUp() {
        chargeRepository = JpaPurchaseCostChargeRepositoryAdapter(chargeInner)
        adjustmentRepository = JpaPurchasePriceAdjustmentRepositoryAdapter(adjustmentInner)
        receiveOrderRepository = JpaReceiveOrderRepositoryAdapter(receiveOrderInner)
    }

    // ===============================================================================================
    // 采购附加费用单
    // ===============================================================================================

    @Test
    @DisplayName("费用单：分摊明细随主单级联落库，枚举按名称、金额 4 位、汇率 6 位小数无损往返")
    fun shouldPersistChargeWithAllocations() {
        val charge = chargeRepository.save(charge("PCC-1", "PO-1", "POSTED").apply {
            receiveOrderCode = "RO-1"
            allocations += PurchaseCostChargeAllocation("SKU-1", BigDecimal("10.0000"), BigDecimal("66.6667"))
            allocations += PurchaseCostChargeAllocation("SKU-2", BigDecimal("5.0000"), BigDecimal("33.3333"))
        })
        em.flush()
        em.clear()

        val loaded = chargeRepository.findByCode("PCC-1")!!

        assertThat(loaded.id).isEqualTo(charge.id)
        assertThat(loaded.status).isEqualTo(PurchaseCostChargeStatus.POSTED)
        assertThat(loaded.allocationMethod).isEqualTo(CostAllocationMethod.BY_QUANTITY)
        assertThat(loaded.counterpartyType).isEqualTo(CounterpartyType.LOGISTICS)
        assertThat(loaded.receiveOrderCode).isEqualTo("RO-1")
        assertThat(loaded.exchangeRate).isEqualTo(BigDecimal("7.200000"))
        assertThat(loaded.amountBase).isEqualTo(BigDecimal("720.0000"))
        assertThat(loaded.allocations.map { it.skuCode }).containsExactly("SKU-1", "SKU-2")
        assertThat(loaded.allocations.map { it.allocatedAmountBase })
            .containsExactly(BigDecimal("66.6667"), BigDecimal("33.3333"))
        assertThat(loaded.allocations.map { it.weightBasis }).containsExactly(BigDecimal("10.0000"), BigDecimal("5.0000"))
        assertThat(loaded.allocations.sumOf { it.allocatedAmountBase }).isEqualByComparingTo("100")
    }

    @Test
    @DisplayName("费用单：原地替换分摊明细后旧行被删除，只保留新明细")
    fun shouldReplaceAllocationsWithoutLeavingOrphans() {
        val charge = chargeRepository.save(charge("PCC-1", "PO-1", "DRAFT").apply {
            allocations += PurchaseCostChargeAllocation("SKU-1", BigDecimal.ONE, BigDecimal("50.0000"))
            allocations += PurchaseCostChargeAllocation("SKU-2", BigDecimal.ONE, BigDecimal("50.0000"))
        })
        em.flush()
        em.clear()

        val loaded = chargeRepository.findByCode("PCC-1")!!
        loaded.allocations.clear()
        loaded.allocations += PurchaseCostChargeAllocation("SKU-3", BigDecimal("3.0000"), BigDecimal("100.0000"))
        chargeRepository.save(loaded)
        em.flush()
        em.clear()

        val reloaded = chargeRepository.findByCode("PCC-1")!!
        assertThat(reloaded.allocations.map { it.skuCode }).containsExactly("SKU-3")
        assertThat(countRows("purchase_cost_charge_allocation")).isEqualTo(1)
    }

    @Test
    @DisplayName("费用单：按采购单编码与状态过滤的全部组合返回正确结果，按创建先后倒序且分页不重不漏")
    fun shouldSearchChargesWithNullableFilters() {
        chargeRepository.save(charge("PCC-A1", "PO-A", "DRAFT"))
        chargeRepository.save(charge("PCC-B1", "PO-B", "DRAFT"))
        chargeRepository.save(charge("PCC-B2", "PO-B", "POSTED"))
        chargeRepository.save(charge("PCC-B3", "PO-B", "POSTED").apply { receiveOrderCode = "RO-1" })
        em.flush()
        em.clear()

        val cases = listOf(
            SearchCase(null, null, listOf("PCC-B3", "PCC-B2", "PCC-B1", "PCC-A1")),
            SearchCase("PO-A", null, listOf("PCC-A1")),
            SearchCase(null, PurchaseCostChargeStatus.POSTED, listOf("PCC-B3", "PCC-B2")),
            SearchCase("PO-B", PurchaseCostChargeStatus.DRAFT, listOf("PCC-B1")),
            SearchCase("PO-B", PurchaseCostChargeStatus.REVERSED, emptyList()),
        )
        for (case in cases) {
            val page = chargeRepository.search(case.poCode, case.status, PageRequest.of(0, 20))

            assertThat(page.content.map { it.chargeCode }).describedAs("检索条件: %s", case).isEqualTo(case.expected)
            assertThat(page.totalElements).isEqualTo(case.expected.size.toLong())
        }

        val page0 = chargeRepository.search(null, null, PageRequest.of(0, 3))
        val page1 = chargeRepository.search(null, null, PageRequest.of(1, 3))
        assertThat(page0.content.map { it.chargeCode }).containsExactly("PCC-B3", "PCC-B2", "PCC-B1")
        assertThat(page1.content.map { it.chargeCode }).containsExactly("PCC-A1")
        assertThat(page0.totalElements).isEqualTo(4L)
        assertThat(chargeRepository.search(null, null, PageRequest.of(9, 2)).content).isEmpty()
    }

    @Test
    @DisplayName("费用单：编码判重、按状态计数与基础读写正常委托，删除主单级联删除明细")
    fun shouldDelegateChargeCrudAndCounting() {
        val saved = chargeRepository.save(charge("PCC-1", "PO-1", "POSTED").apply {
            allocations += PurchaseCostChargeAllocation("SKU-1", BigDecimal.ONE, BigDecimal.ONE)
        })
        chargeRepository.save(charge("PCC-2", "PO-1", "REVERSED"))
        em.flush()
        em.clear()

        assertThat(chargeRepository.existsByCode("PCC-1")).isTrue()
        assertThat(chargeRepository.existsByCode("pcc-1")).isFalse()
        assertThat(chargeRepository.findById(saved.id!!)!!.chargeCode).isEqualTo("PCC-1")
        assertThat(chargeRepository.findById(Long.MAX_VALUE)).isNull()
        assertThat(chargeRepository.findAll()).hasSize(2)
        assertThat(chargeRepository.findAll(PageRequest.of(0, 1)).content).hasSize(1)
        assertThat(chargeRepository.countByStatus(PurchaseCostChargeStatus.POSTED)).isEqualTo(1L)
        assertThat(chargeRepository.countByStatus(PurchaseCostChargeStatus.REVERSED)).isEqualTo(1L)
        assertThat(chargeRepository.countByStatus(PurchaseCostChargeStatus.DRAFT)).isZero()

        assertThat(chargeRepository.deleteById(saved.id!!)).isTrue()
        assertThat(chargeRepository.deleteById(saved.id!!)).isFalse()
        em.flush()
        assertThat(chargeRepository.findAll()).hasSize(1)
        assertThat(countRows("purchase_cost_charge_allocation")).isZero()
    }

    @Test
    @DisplayName("费用单：乐观锁——更新时版本号自增，基于过期版本的更新被拒绝")
    fun shouldRejectStaleChargeUpdate() {
        val saved = chargeRepository.save(charge("PCC-1", "PO-1", "DRAFT"))
        em.flush()
        em.clear()

        // stale 停留在 version=0 的快照；fresh 随后把库内版本推进到 1
        val stale = chargeRepository.findById(saved.id!!)!!
        em.detach(stale)
        val fresh = chargeRepository.findById(saved.id!!)!!
        fresh.status = PurchaseCostChargeStatus.POSTED
        chargeRepository.save(fresh)
        em.flush()
        assertThat(fresh.version).isEqualTo(1L)

        stale.status = PurchaseCostChargeStatus.POSTED
        // Spring Data 仓储代理把 Jakarta OptimisticLockException 翻译为 9001 对应的 Spring 异常类型
        assertThatThrownBy {
            chargeRepository.save(stale)
            em.flush()
        }.isInstanceOf(ObjectOptimisticLockingFailureException::class.java)

        em.clear()
        assertThat(chargeRepository.findById(saved.id!!)!!.version).isEqualTo(1L)
    }

    // ===============================================================================================
    // 采购事后价差调账单
    // ===============================================================================================

    @Test
    @DisplayName("调账单：明细随主单级联落库，枚举、可空单价调整额与金额精度无损往返")
    fun shouldPersistAdjustmentWithItems() {
        val adjustment = adjustmentRepository.save(adjustment("PPA-1", "RO-1", "DRAFT").apply {
            items += PurchasePriceAdjustmentItem(
                skuCode = "SKU-1",
                originalQty = 100,
                adjustQty = -30,
                deltaUnitPrice = BigDecimal("1.2345"),
                deltaAmount = BigDecimal("-30.0000"),
                deltaCostBase = BigDecimal("-26.5487"),
            )
            items += PurchasePriceAdjustmentItem(
                skuCode = "SKU-2",
                originalQty = 50,
                deltaAmount = BigDecimal("-10.0000"),
                deltaCostBase = BigDecimal("-8.8496"),
            )
        })
        em.flush()
        em.clear()

        val loaded = adjustmentRepository.findByCode("PPA-1")!!

        assertThat(loaded.id).isEqualTo(adjustment.id)
        assertThat(loaded.adjustmentType).isEqualTo(CostAdjustmentType.RED_REVERSAL)
        assertThat(loaded.snapshotMode).isEqualTo(CostAdjustmentMode.RETROACTIVE_REPLAY)
        assertThat(loaded.status).isEqualTo(PurchasePriceAdjustmentStatus.DRAFT)
        assertThat(loaded.warehouseCode).isEqualTo("WH-1")
        assertThat(loaded.reasonCode).isEqualTo("SUPPLIER_DISCOUNT")
        assertThat(loaded.items).hasSize(2)
        assertThat(loaded.items[0].deltaUnitPrice).isEqualTo(BigDecimal("1.2345"))
        assertThat(loaded.items[0].deltaCostBase).isEqualTo(BigDecimal("-26.5487"))
        assertThat(loaded.items[1].deltaUnitPrice).isNull()
        assertThat(loaded.items[1].adjustQty).isEqualTo(0)
        assertThat(loaded.items[1].deltaCostBase).isEqualTo(BigDecimal("-8.8496"))
    }

    @Test
    @DisplayName("调账单：采购单 / 收货单 / 状态三个可空条件的全部组合返回正确结果，按创建先后倒序")
    fun shouldSearchAdjustmentsWithNullableFilters() {
        adjustmentRepository.save(adjustment("PPA-1", "RO-1", "DRAFT").apply { purchaseOrderCode = "PO-A" })
        adjustmentRepository.save(adjustment("PPA-2", "RO-2", "POSTED").apply { purchaseOrderCode = "PO-A" })
        adjustmentRepository.save(adjustment("PPA-3", "RO-2", "POSTED").apply { purchaseOrderCode = "PO-B" })
        adjustmentRepository.save(adjustment("PPA-4", "RO-3", "CANCELLED").apply { purchaseOrderCode = "PO-B" })
        em.flush()
        em.clear()

        val cases = listOf(
            AdjustmentSearchCase(null, null, null, listOf("PPA-4", "PPA-3", "PPA-2", "PPA-1")),
            AdjustmentSearchCase("PO-A", null, null, listOf("PPA-2", "PPA-1")),
            AdjustmentSearchCase(null, "RO-2", null, listOf("PPA-3", "PPA-2")),
            AdjustmentSearchCase(null, null, PurchasePriceAdjustmentStatus.POSTED, listOf("PPA-3", "PPA-2")),
            AdjustmentSearchCase("PO-A", null, PurchasePriceAdjustmentStatus.DRAFT, listOf("PPA-1")),
            AdjustmentSearchCase(null, "RO-2", PurchasePriceAdjustmentStatus.POSTED, listOf("PPA-3", "PPA-2")),
            AdjustmentSearchCase("PO-B", "RO-3", null, listOf("PPA-4")),
            AdjustmentSearchCase("PO-B", "RO-3", PurchasePriceAdjustmentStatus.CANCELLED, listOf("PPA-4")),
        )
        for (case in cases) {
            val page = adjustmentRepository.search(case.poCode, case.roCode, case.status, PageRequest.of(0, 20))

            assertThat(page.content.map { it.adjustmentCode }).describedAs("检索条件: %s", case).isEqualTo(case.expected)
            assertThat(page.totalElements).isEqualTo(case.expected.size.toLong())
        }

        val page1 = adjustmentRepository.search(null, null, null, PageRequest.of(1, 3))
        assertThat(page1.content.map { it.adjustmentCode }).containsExactly("PPA-1")
        assertThat(page1.totalElements).isEqualTo(4L)
    }

    @Test
    @DisplayName("调账单：编码判重、按状态计数与删除级联明细")
    fun shouldDelegateAdjustmentCrudAndCounting() {
        val saved = adjustmentRepository.save(adjustment("PPA-1", "RO-1", "POSTED").apply {
            items += PurchasePriceAdjustmentItem("SKU-1", 10, deltaAmount = BigDecimal.ONE, deltaCostBase = BigDecimal.ONE)
        })
        adjustmentRepository.save(adjustment("PPA-2", "RO-1", "CANCELLED"))
        em.flush()
        em.clear()

        assertThat(adjustmentRepository.existsByCode("PPA-1")).isTrue()
        assertThat(adjustmentRepository.existsByCode("PPA-9")).isFalse()
        assertThat(adjustmentRepository.findAll()).hasSize(2)
        assertThat(adjustmentRepository.findAll(PageRequest.of(0, 5)).totalElements).isEqualTo(2L)
        assertThat(adjustmentRepository.countByStatus(PurchasePriceAdjustmentStatus.POSTED)).isEqualTo(1L)
        assertThat(adjustmentRepository.countByStatus(PurchasePriceAdjustmentStatus.CANCELLED)).isEqualTo(1L)
        assertThat(adjustmentRepository.countByStatus(PurchasePriceAdjustmentStatus.DRAFT)).isZero()

        assertThat(adjustmentRepository.deleteById(saved.id!!)).isTrue()
        em.flush()
        assertThat(adjustmentRepository.findAll()).hasSize(1)
        assertThat(countRows("purchase_price_adjustment_item")).isZero()
    }

    @Test
    @DisplayName("调账单：乐观锁——更新时版本号自增，基于过期版本的更新被拒绝")
    fun shouldRejectStaleAdjustmentUpdate() {
        val saved = adjustmentRepository.save(adjustment("PPA-1", "RO-1", "DRAFT"))
        em.flush()
        em.clear()

        val stale = adjustmentRepository.findById(saved.id!!)!!
        em.detach(stale)
        val fresh = adjustmentRepository.findById(saved.id!!)!!
        fresh.status = PurchasePriceAdjustmentStatus.POSTED
        adjustmentRepository.save(fresh)
        em.flush()
        assertThat(fresh.version).isEqualTo(1L)

        stale.status = PurchasePriceAdjustmentStatus.CANCELLED
        assertThatThrownBy {
            adjustmentRepository.save(stale)
            em.flush()
        }.isInstanceOf(ObjectOptimisticLockingFailureException::class.java)

        em.clear()
        assertThat(adjustmentRepository.findById(saved.id!!)!!.status).isEqualTo(PurchasePriceAdjustmentStatus.POSTED)
    }

    // ===============================================================================================
    // 收货单成本相关查询与多币种列
    // ===============================================================================================

    @Test
    @DisplayName("收货单：按采购单编码查询已确认收货单时带出明细、按创建先后升序，草稿与无关单据不返回")
    fun shouldFindConfirmedReceiveOrdersWithItemsByPurchaseOrderCodes() {
        receiveOrderRepository.save(receiveOrder("RO-1", ReceiveOrderStatus.CONFIRMED, "PO-A" to 2))
        receiveOrderRepository.save(receiveOrder("RO-2", ReceiveOrderStatus.DRAFT, "PO-A" to 1))
        receiveOrderRepository.save(receiveOrder("RO-3", ReceiveOrderStatus.CONFIRMED, "PO-B" to 3))
        receiveOrderRepository.save(receiveOrder("RO-4", ReceiveOrderStatus.CONFIRMED, "PO-C" to 4))
        receiveOrderRepository.save(receiveOrder("RO-5", ReceiveOrderStatus.CONFIRMED, "PO-A" to 5, "PO-B" to 1))
        em.flush()
        em.clear()

        val matched = receiveOrderRepository.findConfirmedByPurchaseOrderCodes(listOf("PO-A", "PO-B"))

        assertThat(matched.map { it.receiveOrderCode }).containsExactly("RO-1", "RO-3", "RO-5")
        // 明细已随查询带出（JOIN FETCH），不依赖懒加载会话
        assertThat(matched[2].items.map { "${it.purchaseOrderCode}:${it.skuCode}:${it.quantity}" })
            .containsExactly("PO-A:SKU-1:5", "PO-B:SKU-1:1")
        assertThat(receiveOrderRepository.findConfirmedByPurchaseOrderCodes(listOf("PO-ZZ"))).isEmpty()
        assertThat(receiveOrderRepository.findConfirmedByPurchaseOrderCodes(emptyList())).isEmpty()
    }

    @Test
    @DisplayName("多币种列：采购单 / 收货单行 / 采购退货的币种、汇率、税率与到仓成本列无损往返")
    fun shouldPersistMultiCurrencyColumns() {
        val purchaseOrder = em.persist(
            PurchaseOrder().apply {
                purchaseOrderCode = "PO-USD"
                supplierCode = "SUP-1"
                currencyCode = "USD"
                exchangeRate = BigDecimal("7.123456")
                taxIncluded = true
                taxRate = BigDecimal("0.1300")
                goodsAmountExclTax = BigDecimal("300.0000")
                taxAmount = BigDecimal("39.0000")
                totalAmount = BigDecimal("339.0000")
                extraCostTotalBase = BigDecimal("66.6667")
                items += PurchaseOrderItem("SKU-1", 10, BigDecimal("113.0000")).apply {
                    unitPriceExclTax = BigDecimal("100.0000")
                    unitTaxAmount = BigDecimal("13.0000")
                    allocatedExtraCostBase = BigDecimal("66.6667")
                    landedUnitCostBase = BigDecimal("718.912290")
                }
            },
        )
        val receiveOrder = receiveOrderRepository.save(receiveOrder("RO-1", ReceiveOrderStatus.CONFIRMED, "PO-USD" to 6).apply {
            items[0].unitGoodsCostBase = BigDecimal("712.345600")
            items[0].unitExtraCostBase = BigDecimal("4.000000")
            items[0].unitLandedCostBase = BigDecimal("716.345600")
            items[0].totalCostBase = BigDecimal("4298.0736")
            items[0].currencyCode = "USD"
            items[0].exchangeRate = BigDecimal("7.123456")
        })
        val purchaseReturn = em.persist(
            PurchaseReturn().apply {
                returnCode = "PR-1"
                supplierCode = "SUP-1"
                currencyCode = "USD"
                exchangeRate = BigDecimal("7.123456")
                taxIncluded = true
                taxRate = BigDecimal("0.1300")
            },
        )
        em.flush()
        em.clear()

        val loadedPo = em.find(PurchaseOrder::class.java, purchaseOrder.id)!!
        assertThat(loadedPo.currencyCode).isEqualTo("USD")
        assertThat(loadedPo.exchangeRate).isEqualTo(BigDecimal("7.123456"))
        assertThat(loadedPo.taxIncluded).isTrue()
        assertThat(loadedPo.taxRate).isEqualTo(BigDecimal("0.1300"))
        assertThat(loadedPo.extraCostTotalBase).isEqualTo(BigDecimal("66.6667"))
        assertThat(loadedPo.items.single().landedUnitCostBase).isEqualTo(BigDecimal("718.912290"))
        assertThat(loadedPo.items.single().unitPriceExclTax).isEqualTo(BigDecimal("100.0000"))

        val loadedRo = receiveOrderRepository.findByCode("RO-1")!!
        val roItem = loadedRo.items.single()
        assertThat(roItem.totalCostBase).isEqualTo(BigDecimal("4298.0736"))
        assertThat(roItem.unitLandedCostBase).isEqualTo(BigDecimal("716.345600"))
        assertThat(roItem.currencyCode).isEqualTo("USD")
        assertThat(roItem.exchangeRate).isEqualTo(BigDecimal("7.123456"))
        assertThat(loadedRo.id).isEqualTo(receiveOrder.id)

        val loadedReturn = em.find(PurchaseReturn::class.java, purchaseReturn.id)!!
        assertThat(loadedReturn.currencyCode).isEqualTo("USD")
        assertThat(loadedReturn.exchangeRate).isEqualTo(BigDecimal("7.123456"))
        assertThat(loadedReturn.taxIncluded).isTrue()
        assertThat(loadedReturn.taxRate).isEqualTo(BigDecimal("0.1300"))
    }

    // ===============================================================================================
    // 夹具
    // ===============================================================================================

    /** 一组费用单检索条件及其应命中的费用单（按返回顺序）。 */
    private data class SearchCase(val poCode: String?, val status: PurchaseCostChargeStatus?, val expected: List<String>)

    /** 一组调账单检索条件及其应命中的调账单（按返回顺序）。 */
    private data class AdjustmentSearchCase(
        val poCode: String?,
        val roCode: String?,
        val status: PurchasePriceAdjustmentStatus?,
        val expected: List<String>,
    )

    private fun charge(code: String, poCode: String, status: String) = PurchaseCostCharge().apply {
        chargeCode = code
        purchaseOrderCode = poCode
        costItemType = "FREIGHT"
        allocationMethod = CostAllocationMethod.BY_QUANTITY
        capitalizable = true
        currencyCode = "USD"
        exchangeRate = BigDecimal("7.200000")
        amount = BigDecimal("100.0000")
        amountBase = BigDecimal("720.0000")
        counterpartyType = CounterpartyType.LOGISTICS
        counterpartyCode = "LOG-1"
        generateSettlement = true
        this.status = PurchaseCostChargeStatus.valueOf(status)
    }

    private fun adjustment(code: String, roCode: String, status: String) =
        PurchasePriceAdjustment().apply {
            adjustmentCode = code
            purchaseOrderCode = "PO-1"
            receiveOrderCode = roCode
            warehouseCode = "WH-1"
            adjustmentType = CostAdjustmentType.RED_REVERSAL
            snapshotMode = CostAdjustmentMode.RETROACTIVE_REPLAY
            adjustSettlement = true
            currencyCode = "USD"
            exchangeRate = BigDecimal("7.200000")
            totalDeltaAmount = BigDecimal("-40.0000")
            totalDeltaCostBase = BigDecimal("-35.3983")
            reasonCode = "SUPPLIER_DISCOUNT"
            reasonDetail = "供应商事后折让"
            this.status = PurchasePriceAdjustmentStatus.valueOf(status)
        }

    private fun receiveOrder(code: String, status: ReceiveOrderStatus, vararg lines: Pair<String, Int>): ReceiveOrder {
        val receiveOrder = ReceiveOrder().apply {
            receiveOrderCode = code
            supplierCode = "SUP-1"
            warehouseCode = "WH-1"
            this.status = status
        }
        for ((poCode, quantity) in lines) {
            receiveOrder.items += ReceiveOrderItem(poCode, "SKU-1", quantity)
        }
        return receiveOrder
    }

    private fun countRows(table: String): Long =
        em.entityManager.createNativeQuery("select count(*) from $table").singleResult as Long
}
