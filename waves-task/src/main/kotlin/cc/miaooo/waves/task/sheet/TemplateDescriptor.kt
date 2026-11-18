package cc.miaooo.waves.task.sheet

/**
 * 模板描述符：`@SheetModel` bean 反射编译后的不可变列定义，即
 * `[{顺序位置, 表头名称, 数据源path, 示例值}, ...]`。模板下载、表头校验、
 * 通用 parse/validate、结果文件回写都由它驱动。
 */
data class TemplateDescriptor(
    val type: String,
    val name: String,
    val columns: List<ColumnDef>,   // 已按 order 排序
) {
    fun column(property: String): ColumnDef? = columns.firstOrNull { it.property == property }

    /** 导入方向可见列。 */
    val importColumns: List<ColumnDef> get() = columns.filter { it.direction != Direction.EXPORT }

    /** 表头是否与导入列一致（集合语义，顺序不要求——按列名读取，顺序不一致仅警告）。 */
    fun headersMatch(actualHeaders: List<String>): HeaderCheck {
        val expected = importColumns.map { it.header }.toSet()
        val actual = actualHeaders.toSet()
        val missing = expected - actual
        val extra = actual - expected
        return HeaderCheck(
            ok = missing.isEmpty() && extra.isEmpty(),
            missing = missing,
            extra = extra,
            orderWarn = actualHeaders != importColumns.map { it.header } && missing.isEmpty() && extra.isEmpty(),
        )
    }

    data class HeaderCheck(
        val ok: Boolean,
        val missing: Set<String>,
        val extra: Set<String>,
        val orderWarn: Boolean,
    )
}

data class ColumnDef(
    val order: Int,
    val property: String,                       // bean 属性名
    val header: String,                         // 表头名
    val required: Boolean,
    val dataType: SheetDataType,
    val example: String,
    val dataSource: String?,                    // null = 无搜索下拉
    val enumValues: List<Pair<String, String>>?, // (code, 展示名)，enum 字段自动生成
    val target: String,                         // save 请求体 JSON path
    val businessKey: Boolean,
    val direction: Direction,
) {
    val isEnum: Boolean get() = enumValues != null
}
