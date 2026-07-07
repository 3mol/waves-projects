package cc.miaooo.waves.task.handler

import java.io.OutputStream

/**
 * 导出端口。`query` 拉数据，`render` 把数据写进 xlsx。
 */
interface Exporter {

    /** 业务类型（如 "inventory.snapshot"）。 */
    val type: String

    /** 按 params 查询数据。 */
    fun query(params: Map<String, String>): List<Any>

    /** 把数据渲染成 xlsx 写到 [out]。 */
    fun render(rows: List<Any>, out: OutputStream)
}

/** BackgroundJob 的执行结果。 */
data class JobResult(
    val ok: Boolean,
    val message: String = "",
    val data: Map<String, Any?> = emptyMap(),
)
