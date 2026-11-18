package cc.miaooo.waves.task.sheet

/**
 * 声明式表格模型注解：一个 data class 加 [SheetModel] + [SheetField] 即成为一个
 * 可导入/可导出的模板定义（单一事实来源：bean 变 → 模板变）。
 *
 * 见 `docs/import-export-framework-design.md` §2。
 */

/** 类级：声明该 bean 是一个可导入/可导出的表格模型。 */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
annotation class SheetModel(
    /** 全局唯一类型（如 "importer.goods.sku"），任务创建与 binding 路由都引用它。 */
    val type: String,
    /** 人可读名（如 "SKU 导入模板"）。 */
    val name: String,
)

/** 字段级：一列。 */
@Target(AnnotationTarget.PROPERTY)
@Retention(AnnotationRetention.RUNTIME)
annotation class SheetField(
    /** 列顺序，模板与结果文件都按它排。 */
    val order: Int,
    /** 表头名，默认取属性名。 */
    val header: String = "",
    /** 导入必填。 */
    val required: Boolean = true,
    /** 示例值，模板下载时写入第二行示例行。 */
    val example: String = "",
    /** 数据类型，决定导入转换与校验。 */
    val dataType: SheetDataType = SheetDataType.TEXT,
    /** 字典/搜索型 list 接口 path（DICT 列下拉搜索用），enum 字段无须配置。 */
    val dataSource: String = "",
    /** 对应 save 接口请求体里的 JSON path（点路径，如 "spu.code"）；默认取属性名。 */
    val target: String = "",
    /** 是否业务键（导入时用于文件内重复检测）。 */
    val businessKey: Boolean = false,
    /** 出现方向：导入模板 / 导出模板 / 双向。 */
    val direction: Direction = Direction.BOTH,
)

enum class SheetDataType { TEXT, NUMBER, DATE, DICT }

enum class Direction { IMPORT, EXPORT, BOTH }
