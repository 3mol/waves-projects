package cc.miaooo.waves.transfer.service

import cc.miaooo.waves.common.event.DomainEvent
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.transfer.dto.CreateTransferPlanRequest
import cc.miaooo.waves.transfer.dto.ImportQuotaBatchItem
import cc.miaooo.waves.transfer.dto.ImportQuotaBatchRequest
import cc.miaooo.waves.transfer.dto.QuotaLineRequest
import cc.miaooo.waves.transfer.dto.QuotaRemainingResponse
import cc.miaooo.waves.transfer.entity.WarehouseSkuKey
import cc.miaooo.waves.transfer.repository.InMemoryTransferPlanRepository
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

/** 记录发布事件的桩 publisher，供取消事件断言 */
private class RecordingPublisher : EventPublisher {
    val events = mutableListOf<DomainEvent<*, *>>()
    override fun publish(event: DomainEvent<*, *>) {
        events += event
    }
}

class TransferPlanServiceTest {

    private lateinit var repository: InMemoryTransferPlanRepository
    private lateinit var publisher: RecordingPublisher
    private lateinit var service: TransferPlanService

    @BeforeEach
    fun setUp() {
        repository = InMemoryTransferPlanRepository()
        publisher = RecordingPublisher()
        service = TransferPlanService(
            repository,
            PlanQuotaGuard { _: String -> emptyMap<WarehouseSkuKey, Int>() },
            { _: String -> emptyMap() },
            publisher,
        )
    }

    private fun batch(taskCode: String, vararg lines: QuotaLineRequest) =
        ImportQuotaBatchRequest(taskCode, lines.toList())

    private fun line(wh: String, sku: String, qty: Int) = QuotaLineRequest(wh, sku, qty)

    private fun serviceWithOccupation(occupation: Map<WarehouseSkuKey, Int>): TransferPlanService =
        TransferPlanService(
            InMemoryTransferPlanRepository(),
            PlanQuotaGuard { _: String -> occupation },
            { _: String -> occupation },
            RecordingPublisher(),
        )

    @Test
    fun `创建计划为 DRAFT 且编码查重`() {
        service.create(CreateTransferPlanRequest("TP-001", "测试"))
        val e = assertThrows<BusinessException> {
            service.create(CreateTransferPlanRequest("TP-001"))
        }
        assertEquals(BusinessException.TRANSFER_PLAN_CODE_DUPLICATE, e.code)
        assertEquals("DRAFT", service.getByCode("TP-001").status)
    }

    @Test
    fun `重复 importTaskCode 导入整批拒绝且已有批次不受影响`() {
        service.create(CreateTransferPlanRequest("TP-001"))
        service.importBatch("TP-001", batch("IMP-1", line("W1", "SKU-1", 10)))
        val e = assertThrows<BusinessException> {
            service.importBatch("TP-001", batch("IMP-1", line("W1", "SKU-2", 5)))
        }
        assertEquals(BusinessException.QUOTA_BATCH_IMPORT_DUPLICATE, e.code)
        val plan = service.getByCode("TP-001")
        assertEquals(1, plan.batches.size)
        assertEquals(listOf("SKU-1"), plan.batches[0].lines.map { it.skuCode })
    }

    @Test
    fun `同键多行导入合并求和且批次编码递增`() {
        service.create(CreateTransferPlanRequest("TP-001"))
        service.importBatch("TP-001", batch("IMP-1", line("W1", "SKU-1", 10), line("W1", "SKU-1", 5)))
        service.importBatch("TP-001", batch("IMP-2", line("W1", "SKU-2", 3)))
        val plan = service.getByCode("TP-001")
        assertEquals(listOf("TP-001-B1", "TP-001-B2"), plan.batches.map { it.batchCode })
        assertEquals(15, plan.batches[0].lines.single { it.skuCode == "SKU-1" }.quantity)
    }

    @Test
    fun `无批次计划不可提交`() {
        service.create(CreateTransferPlanRequest("TP-001"))
        val e = assertThrows<BusinessException> { service.submit("TP-001") }
        assertEquals(BusinessException.TRANSFER_PLAN_STATUS_INVALID, e.code)
    }

    @Test
    fun `状态机 提交-完结 与终态拒绝迁移`() {
        service.create(CreateTransferPlanRequest("TP-001"))
        service.importBatch("TP-001", batch("IMP-1", line("W1", "SKU-1", 10)))
        service.submit("TP-001")
        assertEquals("SUBMITTED", service.getByCode("TP-001").status)
        service.finish("TP-001")
        assertEquals("FINISHED", service.getByCode("TP-001").status)
        val e = assertThrows<BusinessException> { service.submit("TP-001") }
        assertEquals(BusinessException.TRANSFER_PLAN_STATUS_INVALID, e.code)
    }

    @Test
    fun `PERFORMING 起禁导入 扩容走新计划`() {
        service.create(CreateTransferPlanRequest("TP-001"))
        service.importBatch("TP-001", batch("IMP-1", line("W1", "SKU-1", 10)))
        service.submit("TP-001")
        // startPerforming 由 TransferOrderConfirmed 事件消费触发（#43 接入消费器）
        repository.findByCode("TP-001")!!.let {
            it.startPerforming()
            repository.save(it)
        }
        val e = assertThrows<BusinessException> {
            service.importBatch("TP-001", batch("IMP-2", line("W1", "SKU-1", 5)))
        }
        assertEquals(BusinessException.TRANSFER_PLAN_STATUS_INVALID, e.code)
    }

    @Test
    fun `startPerforming 幂等 重投安全`() {
        service.create(CreateTransferPlanRequest("TP-001"))
        service.importBatch("TP-001", batch("IMP-1", line("W1", "SKU-1", 10)))
        service.submit("TP-001")
        val plan = repository.findByCode("TP-001")!!
        plan.startPerforming()
        plan.startPerforming() // 幂等跳过，不上抛进 DLT
        repository.save(plan)
        assertEquals("PERFORMING", service.getByCode("TP-001").status)
    }

    @Test
    fun `删除被占用批次被拒绝 未占用批次删除成功`() {
        // 占用 5：删除 B1 后仍剩 B2 的 10 ≥ 5 允许；删除 B2 后剩 0 < 5 拒绝
        val occupiedService = serviceWithOccupation(mapOf(WarehouseSkuKey("W1", "SKU-1") to 5))
        occupiedService.create(CreateTransferPlanRequest("TP-001"))
        occupiedService.importBatch("TP-001", batch("IMP-1", line("W1", "SKU-1", 10)))
        occupiedService.importBatch("TP-001", batch("IMP-2", line("W1", "SKU-1", 10)))

        val after = occupiedService.removeBatch("TP-001", "TP-001-B1")
        assertEquals(listOf("TP-001-B2"), after.batches.map { it.batchCode })

        val e = assertThrows<BusinessException> {
            occupiedService.removeBatch("TP-001", "TP-001-B2")
        }
        assertEquals(BusinessException.TRANSFER_PLAN_HAS_ACTIVE_OCCUPATION, e.code)
    }

    @Test
    fun `存在活跃占用时取消被拒绝 占用清零后可取消并发布事件`() {
        val occupiedService = serviceWithOccupation(mapOf(WarehouseSkuKey("W1", "SKU-1") to 1))
        occupiedService.create(CreateTransferPlanRequest("TP-001"))
        occupiedService.importBatch("TP-001", batch("IMP-1", line("W1", "SKU-1", 10)))
        val e = assertThrows<BusinessException> { occupiedService.cancel("TP-001") }
        assertEquals(BusinessException.TRANSFER_PLAN_HAS_ACTIVE_OCCUPATION, e.code)

        service.create(CreateTransferPlanRequest("TP-001"))
        service.importBatch("TP-001", batch("IMP-1", line("W1", "SKU-1", 10)))
        assertEquals("CANCELLED", service.cancel("TP-001").status)
    }

    @Test
    fun `取消计划发布 TransferPlanCancelled 事件`() {
        service.create(CreateTransferPlanRequest("TP-001"))
        service.cancel("TP-001")
        assertEquals(1, publisher.events.size)
        assertTrue(publisher.events[0] is cc.miaooo.waves.common.event.TransferPlanCancelled)
    }

    @Test
    fun `多计划批量导入返回逐条成败 失败不影响成功`() {
        service.create(CreateTransferPlanRequest("TP-001"))
        service.create(CreateTransferPlanRequest("TP-002"))
        val results = service.importBatches(
            listOf(
                ImportQuotaBatchItem("TP-001", "IMP-1", listOf(line("W1", "SKU-1", 10))),
                // TP-003 不存在 → 该条失败
                ImportQuotaBatchItem("TP-003", "IMP-2", listOf(line("W1", "SKU-1", 10))),
                ImportQuotaBatchItem("TP-002", "IMP-3", listOf(line("W1", "SKU-1", 1))),
            )
        )
        assertThat(results).hasSize(3)
        assertTrue(results[0].succeeded)
        assertTrue(!results[1].succeeded)
        assertEquals(BusinessException.TRANSFER_PLAN_NOT_FOUND, results[1].code)
        assertTrue(results[2].succeeded)
        assertEquals(1, service.getByCode("TP-001").batches.size)
        assertEquals(1, service.getByCode("TP-002").batches.size)
    }

    @Test
    fun `余量查询等于批次行合计减占用`() {
        val occupiedService = serviceWithOccupation(mapOf(WarehouseSkuKey("W1", "SKU-1") to 3))
        occupiedService.create(CreateTransferPlanRequest("TP-001"))
        occupiedService.importBatch("TP-001", batch("IMP-1", line("W1", "SKU-1", 10), line("W2", "SKU-2", 7)))
        val remaining = occupiedService.remaining("TP-001")
        assertThat(remaining).containsExactlyInAnyOrder(
            QuotaRemainingResponse("W1", "SKU-1", 7),
            QuotaRemainingResponse("W2", "SKU-2", 7),
        )
    }
}
