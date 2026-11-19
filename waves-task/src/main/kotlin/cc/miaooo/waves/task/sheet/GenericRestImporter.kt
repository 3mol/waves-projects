package cc.miaooo.waves.task.sheet

import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.task.excel.IndexedRow
import cc.miaooo.waves.task.excel.SheetData
import cc.miaooo.waves.task.excel.XlsxReader
import cc.miaooo.waves.task.handler.ImportRowResult
import cc.miaooo.waves.task.handler.Importer
import cc.miaooo.waves.task.handler.Violation
import org.slf4j.LoggerFactory
import java.io.InputStream
import java.math.BigDecimal

/**
 * 描述符驱动的通用导入器：不感知任何具体业务 save 接口。
 *
 * - parse：按 descriptor 校验表头（缺列/多列 fatal；顺序不一致仅警告——按列名读取），
 *   跳过模板自带的第二行示例行（按示例值全匹配判定），逐列做 best-effort 类型转换；
 * - validate：必填、类型转换错误、enum/DICT 值合法性、businessKey 文件内重复；
 * - execute：按 [ImportBinding] 组装请求体（target JSON path），经 [RestSaveInvoker]
 *   调 save 接口；
 * - 实现 [Importer.headerNames]/[Importer.rowCells]，供 executor 生成
 *   "原表 + 失败原因列" 的结果文件。
 */
class GenericRestImporter(
    val descriptor: TemplateDescriptor,
    private val binding: ImportBinding,
    private val saveInvoker: RestSaveInvoker,
) : Importer<GenericSheetRow> {

    private val log = LoggerFactory.getLogger(javaClass)

    override val type: String = descriptor.type

    override fun parse(stream: InputStream): List<GenericSheetRow> {
        val sheet: SheetData = XlsxReader.readSheet(stream)
        val check = descriptor.headersMatch(sheet.headers)
        if (!check.ok) {
            val detail = buildList {
                if (check.missing.isNotEmpty()) add("缺少必填列：${check.missing.joinToString(", ")}")
                if (check.extra.isNotEmpty()) add("多余列：${check.extra.joinToString(", ")}（疑似旧模板或用错模板）")
            }.joinToString("；")
            throw IllegalArgumentException("表头与模板不符：$detail")
        }
        if (check.orderWarn) {
            log.warn("type {} 表头顺序与模板不一致，按列名读取", descriptor.type)
        }

        return sheet.rows
            .filterNot { isExampleRow(it) }
            .map { row -> toSheetRow(row) }
    }

    override fun validate(rows: List<GenericSheetRow>): List<Violation> {
        val violations = ArrayList<Violation>()
        val seenKeys = HashMap<String, Int>()   // 联合唯一键 → 首次出现行号

        for (row in rows) {
            // 字段级转换错误（parse 阶段记录）
            row.errors.forEach { (property, message) ->
                violations += Violation(
                    rowIndex = row.rowIndex,
                    field = descriptor.column(property)?.header ?: property,
                    reason = message,
                    fatal = false,
                )
            }

            // 必填
            val missing = descriptor.importColumns.filter { col ->
                col.required && row.values[col.property].isBlank()
            }.map { it.header }
            if (missing.isNotEmpty()) {
                violations += Violation(
                    rowIndex = row.rowIndex,
                    field = missing.joinToString(","),
                    reason = "必填字段为空：${missing.joinToString(", ")}",
                    fatal = false,
                )
            }

            // 表内联合唯一：全部 businessKey 列的值组成联合键（单列场景退化为单列查重）
            val keyCols = descriptor.importColumns.filter { it.businessKey }
            if (keyCols.isNotEmpty()) {
                val displayKey = keyCols.joinToString("/") { row.values[it.property]?.toString()?.trim() ?: "" }
                // 任一 businessKey 列为空视为键不完整，不参与查重（空值由必填校验另行拦截）
                val keyComplete = keyCols.all { !row.values[it.property].isBlank() }
                if (keyComplete) {
                    val key = keyCols.joinToString("\u0001") { row.values[it.property].toString().trim() }
                    val first = seenKeys.putIfAbsent(key, row.rowIndex)
                    if (first != null) {
                        violations += Violation(
                            rowIndex = row.rowIndex,
                            field = keyCols.joinToString(",") { it.header },
                            reason = "文件内重复：$displayKey 已出现在第 $first 行",
                            fatal = false,
                            kind = Violation.KIND_UNIQUE,
                        )
                    }
                }
            }
        }
        return violations
    }

    override fun precheck(rows: List<GenericSheetRow>): List<Violation> {
        val endpoint = binding.validateEndpoint ?: return emptyList()
        // 本地已违规的行不再消耗远端校验（executor 的整单闸门会拦下它们）
        val localInvalidRows = validate(rows).map { it.rowIndex }.toSet()
        val candidates = rows.filter { it.rowIndex !in localInvalidRows }
        if (candidates.isEmpty()) return emptyList()

        val violations = ArrayList<Violation>()
        // 分批控制单次校验请求体大小
        candidates.chunked(PRECHECK_BATCH_SIZE).forEach { batch ->
            val bodies = batch.map { it.requestBody(descriptor.importColumns) }
            try {
                saveInvoker.validateBatch(endpoint, bodies).forEachIndexed { i, check ->
                    if (!check.ok) {
                        violations += Violation(
                            rowIndex = batch[i].rowIndex,
                            field = null,
                            reason = check.message ?: "远端校验未通过",
                            fatal = false,
                            kind = Violation.KIND_REMOTE,
                        )
                    }
                }
            } catch (e: BusinessException) {
                // 远端校验接口不可用：降级——保留已检查批次的确定性违规，
                // 剩余行跳过远端检查，由 execute 阶段的保存前校验兜底
                log.warn("type {} 远端预检查降级: {}", descriptor.type, e.message)
                return violations
            }
        }
        return violations
    }

    override fun execute(item: GenericSheetRow): ImportRowResult {
        val body = item.requestBody(descriptor.importColumns)
        return when (val outcome = saveInvoker.invoke(binding.endpoint, body)) {
            is RestSaveInvoker.SaveOutcome.Ok ->
                ImportRowResult.Success(outcome.businessId.ifEmpty { "-" })
            is RestSaveInvoker.SaveOutcome.Err -> ImportRowResult.Failure(outcome.reason)
        }
    }

    override fun rowKey(item: GenericSheetRow): String? =
        descriptor.importColumns.firstOrNull { it.businessKey }
            ?.let { item.values[it.property]?.toString() }

    // ---- 结果文件支持：原表 + 失败原因列 ----

    override fun headerNames(): List<String> =
        descriptor.importColumns.map { it.header } + RESULT_REASON_HEADER

    override fun rowCells(row: GenericSheetRow): List<Any?> = row.cells(descriptor.importColumns)

    // ---- 内部 ----

    /** 判定是否为模板自带的第二行示例行：所有配置了示例值的列与示例值完全一致。 */
    private fun isExampleRow(row: IndexedRow): Boolean {
        val exampleColumns = descriptor.importColumns.filter { it.example.isNotEmpty() }
        if (exampleColumns.isEmpty() || row.rowIndex != 2) return false
        return exampleColumns.all { col ->
            row.values[col.header]?.toString()?.trim() == col.example
        }
    }

    private fun toSheetRow(indexed: IndexedRow): GenericSheetRow {
        val row = GenericSheetRow(
            rowIndex = indexed.rowIndex,
            values = descriptor.importColumns.associate { col ->
                col.property to indexed.values[col.header]
            },
        )
        descriptor.importColumns.forEach { col ->
            val raw = row.values[col.property]
            if (raw.isBlank()) return@forEach
            try {
                row.converted[col.property] = convert(col, raw)
            } catch (e: IllegalArgumentException) {
                row.errors[col.property] = "列「${col.header}」值非法：${e.message}"
            }
        }
        return row
    }

    private fun convert(col: ColumnDef, raw: Any?): Any? = when (col.dataType) {
        SheetDataType.TEXT -> raw.toString().trim()
        SheetDataType.NUMBER -> toBigDecimal(raw)
            ?: throw IllegalArgumentException("$raw 不是数字")
        SheetDataType.DATE -> raw   // 保持 LocalDate/LocalDateTime/String 原样，save 端解析
        SheetDataType.DICT -> {
            val text = raw.toString().trim()
            if (col.isEnum && col.enumValues!!.none { it.first == text || it.second == text }) {
                throw IllegalArgumentException("$text 不在可选项内（${col.enumValues!!.joinToString("/") { it.first }}）")
            }
            // 用户可能填了展示名：归一成 code
            if (col.isEnum) col.enumValues!!.first { it.first == text || it.second == text }.first else text
        }
    }

    private fun toBigDecimal(raw: Any?): BigDecimal? = when (raw) {
        is BigDecimal -> raw
        is Number -> BigDecimal(raw.toString())
        is String -> raw.trim().takeIf { it.isNotEmpty() }?.toBigDecimalOrNull()
        else -> null
    }

    private fun Any?.isBlank(): Boolean = this == null || this.toString().trim().isEmpty()

    companion object {
        const val RESULT_REASON_HEADER = "失败原因"

        /** 远端预检查分批大小：兼顾单次请求体大小与行级进度可见性。 */
        const val PRECHECK_BATCH_SIZE = 200
    }
}
