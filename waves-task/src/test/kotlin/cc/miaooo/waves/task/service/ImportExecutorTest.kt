package cc.miaooo.waves.task.service

import cc.miaooo.waves.task.entity.Task
import cc.miaooo.waves.task.enum.RowStatus
import cc.miaooo.waves.task.enum.TaskCategory
import cc.miaooo.waves.task.enum.TaskStatus
import cc.miaooo.waves.task.handler.HandlerRegistry
import cc.miaooo.waves.task.handler.ImportRowResult
import cc.miaooo.waves.task.handler.Importer
import cc.miaooo.waves.task.handler.Violation
import cc.miaooo.waves.task.repository.InMemoryTaskRepository
import cc.miaooo.waves.task.repository.InMemoryTaskRowResultRepository
import cc.miaooo.waves.task.service.executor.ImportExecutor
import cc.miaooo.waves.task.storage.TaskStorage
import com.fasterxml.jackson.databind.ObjectMapper
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.NoSuchBeanDefinitionException
import org.springframework.transaction.PlatformTransactionManager
import java.io.ByteArrayInputStream
import java.io.InputStream

/**
 * ImportExecutor 状态机覆盖：SUCCESS / PARTIAL_SUCCESS / FAILED (fatal) /
 * FAILED (all rows fail execute) / parse 失败 / CANCELLED 中途（含内存取消
 * 标记与「取消不被汇总覆盖」）。
 *
 * 用假的 Importer + 内存 storage + 真 InMemoryTaskRepository，避免 Spring 上下文；
 * 无事务管理器（in-memory 形态），事务包装退化为直接执行。
 */
class ImportExecutorTest {

    private lateinit var repository: InMemoryTaskRepository
    private lateinit var rowRepository: InMemoryTaskRowResultRepository
    private lateinit var storage: FakeStorage
    private lateinit var importer: FakeImporter
    private lateinit var cancellationRegistry: TaskCancellationRegistry
    private lateinit var executor: ImportExecutor
    private lateinit var taskCode: String

    @BeforeEach
    fun setUp() {
        repository = InMemoryTaskRepository()
        rowRepository = InMemoryTaskRowResultRepository()
        storage = FakeStorage()
        importer = FakeImporter()
        cancellationRegistry = TaskCancellationRegistry()
        val registry = HandlerRegistry(listOf(importer), emptyList(), emptyList())
        val sheetFramework = cc.miaooo.waves.task.sheet.SheetFramework(
            cc.miaooo.waves.task.sheet.SheetModelRegistry(null, "noop"),
            cc.miaooo.waves.task.sheet.ImportBindingRegistry(emptyList()),
            cc.miaooo.waves.task.sheet.ExportBindingRegistry(emptyList()),
            cc.miaooo.waves.task.sheet.RestSaveInvoker(ObjectMapper(), "http://unused"),
            ObjectMapper(),
            "http://unused",
        )
        executor = ImportExecutor(repository, rowRepository, storage, registry, sheetFramework, ObjectMapper(), cancellationRegistry, 1000, NoTxManagerProvider)
    }

    @Test
    fun `empty file produces SUCCESS`() {
        importer.rowsToParse = emptyList()
        runImport()

        val task = repository.findByCode(taskCode)!!
        assertThat(task.status).isEqualTo(TaskStatus.SUCCESS)
        assertThat(task.totalRows).isEqualTo(0)
        assertThat(task.failedRows).isEqualTo(0)
    }

    @Test
    fun `all rows success produces SUCCESS`() {
        importer.rowsToParse = listOf("a", "b", "c")
        importer.execResults += { ImportRowResult.Success("ok") }
        importer.execResults += { ImportRowResult.Success("ok") }
        importer.execResults += { ImportRowResult.Success("ok") }
        runImport()

        val task = repository.findByCode(taskCode)!!
        assertThat(task.status).isEqualTo(TaskStatus.SUCCESS)
        assertThat(task.totalRows).isEqualTo(3)
        assertThat(task.processedRows).isEqualTo(3)
        assertThat(task.failedRows).isEqualTo(0)
    }

    @Test
    fun `partial failure produces PARTIAL_SUCCESS and writes report`() {
        importer.rowsToParse = listOf("a", "b", "c")
        importer.execResults += { ImportRowResult.Success("ok") }
        importer.execResults += { ImportRowResult.Failure("dup") }
        importer.execResults += { ImportRowResult.Success("ok") }
        runImport()

        val task = repository.findByCode(taskCode)!!
        assertThat(task.status).isEqualTo(TaskStatus.PARTIAL_SUCCESS)
        assertThat(task.failedRows).isEqualTo(1)
        assertThat(task.processedRows).isEqualTo(3)
        assertThat(task.outputFileUrl).isNotNull()
    }

    @Test
    fun `all rows fail execute produces FAILED`() {
        importer.rowsToParse = listOf("a", "b")
        importer.execResults += { ImportRowResult.Failure("err1") }
        importer.execResults += { ImportRowResult.Failure("err2") }
        runImport()

        val task = repository.findByCode(taskCode)!!
        assertThat(task.status).isEqualTo(TaskStatus.FAILED)
        assertThat(task.failedRows).isEqualTo(2)
        assertThat(task.errorMessage).contains("全部 2 行失败")
    }

    @Test
    fun `fatal violation produces FAILED with message`() {
        importer.rowsToParse = listOf("a", "b")
        importer.violations = listOf(
            Violation(rowIndex = -1, field = "header", reason = "缺少必填列: skuCode", fatal = true),
        )
        runImport()

        val task = repository.findByCode(taskCode)!!
        assertThat(task.status).isEqualTo(TaskStatus.FAILED)
        assertThat(task.errorMessage).contains("fatal 校验失败")
        assertThat(task.totalRows).isEqualTo(2)
    }

    @Test
    fun `any non-fatal violation blocks the whole import (precheck gate)`() {
        // 整单闸门：任意预检查违规 → 一行都不执行（需求语义「任意一个有问题都会禁止导入」）
        importer.rowsToParse = listOf("a", "b", "c")
        importer.violations = listOf(
            Violation(rowIndex = 3, field = "skuCode", reason = "为空", fatal = false),
        )
        runImport()

        val task = repository.findByCode(taskCode)!!
        assertThat(task.status).isEqualTo(TaskStatus.FAILED)
        assertThat(task.errorMessage).contains("预检查未过")
        assertThat(task.processedRows).isEqualTo(0)
        assertThat(task.failedRows).isEqualTo(1)
        assertThat(task.outputFileUrl).isNotNull()
    }

    @Test
    fun `row results lifecycle is recorded for sheet importers`() {
        // 声明式 importer（headerNames 非空）才有行级明细：PENDING → SKIPPED/CHECKED → SUCCESS/FAILED
        importer.rowsToParse = listOf("a", "b", "c")
        importer.sheetMode = true
        importer.violations = listOf(
            Violation(rowIndex = 3, field = "skuCode", reason = "为空", fatal = false, kind = Violation.KIND_LOCAL),
        )
        runImport()

        val task = repository.findByCode(taskCode)!!
        assertThat(task.status).isEqualTo(TaskStatus.FAILED)  // 整单闸门
        val rows = rowRepository.findByTaskIdOrderByRowIndex(task.id!!)
        assertThat(rows).hasSize(3)
        // 违规行（rowIndex=3，即第二行）SKIPPED + 原因；其余行 CHECKED（已检查·未导入）
        assertThat(rows[0].status).isEqualTo(RowStatus.CHECKED)
        assertThat(rows[1].status).isEqualTo(RowStatus.SKIPPED)
        assertThat(rows[2].status).isEqualTo(RowStatus.CHECKED)
        assertThat(rows[1].errorMessage).contains("为空")
        assertThat(rows[0].rowKey).isEqualTo("a")
    }

    @Test
    fun `row results reflect execute outcomes when precheck passes`() {
        importer.rowsToParse = listOf("a", "b")
        importer.sheetMode = true
        importer.execResults += { ImportRowResult.Success("ok") }
        importer.execResults += { ImportRowResult.Failure("save err") }
        runImport()

        val task = repository.findByCode(taskCode)!!
        assertThat(task.status).isEqualTo(TaskStatus.PARTIAL_SUCCESS)
        val rows = rowRepository.findByTaskIdOrderByRowIndex(task.id!!)
        assertThat(rows.map { it.status }).containsExactly(RowStatus.SUCCESS, RowStatus.FAILED)
        assertThat(rows[1].errorMessage).isEqualTo("save err")
    }

    @Test
    fun `parse exception produces FAILED`() {
        importer.parseException = RuntimeException("bad xlsx")
        runImport()

        val task = repository.findByCode(taskCode)!!
        assertThat(task.status).isEqualTo(TaskStatus.FAILED)
        assertThat(task.errorMessage).contains("parse 失败")
    }

    @Test
    fun `cancelled mid-flight stops execute`() {
        importer.rowsToParse = listOf("a", "b", "c", "d")
        importer.execResults += { ImportRowResult.Success("a") }
        importer.execResults += {
            val task = repository.findByCode(taskCode)!!
            task.status = TaskStatus.CANCELLED
            repository.save(task)
            ImportRowResult.Success("b")
        }
        runImport()

        val task = repository.findByCode(taskCode)!!
        assertThat(task.status).isEqualTo(TaskStatus.CANCELLED)
        assertThat(task.processedRows).isEqualTo(2)
    }

    @Test
    fun `cancel via in-memory registry stops execute and ends CANCELLED`() {
        importer.rowsToParse = listOf("a", "b", "c")
        importer.execResults += { ImportRowResult.Success("a") }
        importer.execResults += {
            cancellationRegistry.cancel(taskCode)
            ImportRowResult.Success("b")
        }
        runImport()

        val task = repository.findByCode(taskCode)!!
        assertThat(task.status).isEqualTo(TaskStatus.CANCELLED)
        assertThat(task.processedRows).isEqualTo(2)
        // 任务终结后标记清除，不泄漏
        assertThat(cancellationRegistry.isCancelled(taskCode)).isFalse()
    }

    @Test
    fun `cancel landing on last row is not overwritten by summary`() {
        // 旧行为：汇总无条件写回 SUCCESS/PARTIAL，会覆盖并发 cancel 的终态
        importer.rowsToParse = listOf("a", "b")
        importer.execResults += { ImportRowResult.Success("a") }
        importer.execResults += {
            val task = repository.findByCode(taskCode)!!
            task.status = TaskStatus.CANCELLED
            repository.save(task)
            ImportRowResult.Success("b")
        }
        runImport()

        assertThat(repository.findByCode(taskCode)!!.status).isEqualTo(TaskStatus.CANCELLED)
    }

    private fun runImport() {
        val task = Task().apply {
            taskCode = "TASK-TEST-${System.nanoTime()}"
            type = "test.type"
            category = TaskCategory.IMPORT
            status = TaskStatus.PENDING
            inputFileUrl = storage.upload(ByteArrayInputStream(byteArrayOf()), "input.xlsx")
        }
        repository.save(task)
        taskCode = task.taskCode
        executor.run<String>(task.taskCode)
    }
}

/** 无事务管理器场景（in-memory 形态）：ifAvailable 返回 null，事务包装退化为直接执行。 */
private object NoTxManagerProvider : ObjectProvider<PlatformTransactionManager> {
    override fun getObject(): PlatformTransactionManager =
        throw NoSuchBeanDefinitionException(PlatformTransactionManager::class.java)
}

/** 内存 storage：upload 把 byte 数组存起来，download 取出对应 key 的 stream。 */
private class FakeStorage : TaskStorage {
    private val files = mutableMapOf<String, ByteArray>()

    override fun upload(inputStream: InputStream, key: String): String {
        files[key] = inputStream.readBytes()
        return "fake:///$key"
    }

    override fun download(url: String): InputStream {
        val key = url.substringAfterLast('/')
        return ByteArrayInputStream(files[key] ?: error("no file: $key"))
    }

    override fun delete(url: String) {
        files.remove(url.substringAfterLast('/'))
    }
}

/** 假 Importer：通过成员变量控制 parse / validate / execute 行为，便于测试。 */
private class FakeImporter : Importer<String> {
    override val type: String = "test.type"

    var rowsToParse: List<String> = listOf("a", "b")
    var violations: List<Violation> = emptyList()
    var parseException: Throwable? = null
    val execResults: ArrayDeque<() -> ImportRowResult> = ArrayDeque()

    /** 模拟声明式 importer（headerNames 非空 → executor 会记录行级明细）。 */
    var sheetMode: Boolean = false

    override fun parse(stream: InputStream): List<String> {
        parseException?.let { throw it }
        return rowsToParse
    }

    override fun validate(rows: List<String>): List<Violation> = violations

    override fun execute(item: String): ImportRowResult =
        execResults.removeFirstOrNull()?.invoke() ?: ImportRowResult.Success(item)

    override fun headerNames(): List<String>? =
        if (sheetMode) listOf("值", "失败原因") else null

    override fun rowCells(row: String): List<Any?>? =
        if (sheetMode) listOf<Any?>(row) else null

    override fun rowKey(item: String): String? = item
}
