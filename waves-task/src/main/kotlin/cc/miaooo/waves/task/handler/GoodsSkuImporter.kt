package cc.miaooo.waves.task.handler

import cc.miaooo.waves.goods.client.GoodsFeignClient
import cc.miaooo.waves.goods.client.dto.CreateSingleSkuClientRequest
import cc.miaooo.waves.task.excel.IndexedRow
import cc.miaooo.waves.task.excel.SheetData
import cc.miaooo.waves.task.excel.XlsxReader
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import java.io.InputStream
import java.math.BigDecimal

/**
 * goods.sku 导入器试点。
 *
 * 表头契约：skuCode / name / price / spuCode（顺序无关，按列名取值）。
 *
 * 校验规则（全部为 non-fatal，逐行跳过）：
 * - 必填字段任意一个空 → 跳过该行
 * - price <= 0 → 跳过该行
 * - 同文件内 skuCode 重复 → 仅保留首次出现，其余跳过
 *
 * execute 通过 [GoodsFeignClient] 创建 SKU；服务端返回非 200 code 或抛异常都吸收为单行 Failure。
 */
@Component
class GoodsSkuImporter(
    private val goodsFeignClient: GoodsFeignClient,
) : Importer<GoodsSkuImporter.Row> {

    private val log = LoggerFactory.getLogger(javaClass)

    override val type: String = "importer.goods.sku"

    override fun parse(stream: InputStream): List<Row> {
        val sheet: SheetData = XlsxReader.readSheet(stream)
        val missing = REQUIRED_HEADERS.filter { it !in sheet.headers }
        if (missing.isNotEmpty()) {
            throw IllegalArgumentException("缺少必填列表头：${missing.joinToString(", ")}")
        }
        return sheet.rows.map { indexed ->
            Row(
                rowIndex = indexed.rowIndex,
                skuCode = indexed.string(COL_SKU_CODE),
                name = indexed.string(COL_NAME),
                spuCode = indexed.string(COL_SPU_CODE),
                price = indexed.bigDecimal(COL_PRICE),
            )
        }
    }

    override fun validate(rows: List<Row>): List<Violation> {
        val violations = ArrayList<Violation>()
        val seenSkuCodes = HashMap<String, Int>()  // skuCode → 首次出现的 rowIndex

        for (row in rows) {
            // 必填校验
            val missingFields = buildList {
                if (row.skuCode.isNullOrBlank()) add(COL_SKU_CODE)
                if (row.name.isNullOrBlank()) add(COL_NAME)
                if (row.spuCode.isNullOrBlank()) add(COL_SPU_CODE)
                if (row.price == null) add(COL_PRICE)
            }
            if (missingFields.isNotEmpty()) {
                violations += Violation(
                    rowIndex = row.rowIndex,
                    field = missingFields.joinToString(","),
                    reason = "必填字段为空：${missingFields.joinToString(", ")}",
                    fatal = false,
                )
                continue  // 必填缺失时其余校验无意义
            }

            // price > 0
            if (row.price!!.signum() <= 0) {
                violations += Violation(
                    rowIndex = row.rowIndex,
                    field = COL_PRICE,
                    reason = "价格必须大于 0，当前=${row.price}",
                    fatal = false,
                )
            }

            // 文件内重复 skuCode
            val firstSeenAt = seenSkuCodes[row.skuCode]
            if (firstSeenAt != null) {
                violations += Violation(
                    rowIndex = row.rowIndex,
                    field = COL_SKU_CODE,
                    reason = "文件内重复：${row.skuCode} 已出现在第 $firstSeenAt 行",
                    fatal = false,
                )
            } else {
                seenSkuCodes[row.skuCode!!] = row.rowIndex
            }
        }
        return violations
    }

    override fun execute(item: Row): ImportRowResult {
        return try {
            val request = CreateSingleSkuClientRequest(
                spuCode = item.spuCode!!,
                skuCode = item.skuCode!!,
                name = item.name!!,
                price = item.price!!,
            )
            val resp = goodsFeignClient.createSingleSku(request)
            if (resp.code == 200) {
                ImportRowResult.Success(item.skuCode!!)
            } else {
                log.warn(
                    "createSingleSku non-200: skuCode={}, code={}, message={}",
                    item.skuCode, resp.code, resp.message,
                )
                ImportRowResult.Failure("goods 服务返回失败：${resp.code} ${resp.message}")
            }
        } catch (e: Exception) {
            log.warn("createSingleSku threw: skuCode={}", item.skuCode, e)
            ImportRowResult.Failure(e.message ?: e::class.simpleName ?: "unknown")
        }
    }

    /** 表头列名。 */
    data class Row(
        val rowIndex: Int,
        val skuCode: String?,
        val name: String?,
        val spuCode: String?,
        val price: BigDecimal?,
    )

    private companion object {
        const val COL_SKU_CODE = "skuCode"
        const val COL_NAME = "name"
        const val COL_SPU_CODE = "spuCode"
        const val COL_PRICE = "price"
        val REQUIRED_HEADERS = listOf(COL_SKU_CODE, COL_NAME, COL_SPU_CODE, COL_PRICE)
    }
}

/** 从单元格值读 BigDecimal，容错字符串/数字两种形态。 */
private fun IndexedRow.bigDecimal(field: String): BigDecimal? {
    val v = values[field] ?: return null
    return when (v) {
        is BigDecimal -> v
        is Number -> BigDecimal(v.toString())
        is String -> v.trim().takeIf { it.isNotEmpty() }?.toBigDecimalOrNull()
        else -> null
    }
}
