package cc.miaooo.waves.task.sheet

/**
 * 通用行模型：parse 产物，values 以 bean 属性名为 key（由表头按 [ColumnDef.header]
 * 映射而来），converted 存类型转换后的值，errors 存字段级转换错误（validate 阶段
 * 转成 Violation）。
 */
class GenericSheetRow(
    val rowIndex: Int,                          // 原 xlsx 行号（1-based，含表头行）
    val values: Map<String, Any?>,             // header 语义的原始值，property 为 key
    val converted: MutableMap<String, Any?> = LinkedHashMap(),
    val errors: MutableMap<String, String> = LinkedHashMap(),
) {
    fun cells(columns: List<ColumnDef>): List<Any?> = columns.map { values[it.property] }

    /** 按 target JSON path 组装 save 请求体（点路径展开嵌套对象）。 */
    fun requestBody(columns: List<ColumnDef>): Map<String, Any?> {
        val root = LinkedHashMap<String, Any?>()
        columns.filter { it.direction != Direction.EXPORT }
            .forEach { col ->
                val value = converted[col.property] ?: return@forEach
                val segments = col.target.split('.')
                var node: MutableMap<String, Any?> = root
                for (seg in segments.dropLast(1)) {
                    @Suppress("UNCHECKED_CAST")
                    val next = node.getOrPut(seg) { LinkedHashMap<String, Any?>() } as? MutableMap<String, Any?>
                        ?: return@forEach
                    node = next
                }
                node[segments.last()] = value
            }
        return root
    }
}
