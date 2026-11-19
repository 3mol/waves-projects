package cc.miaooo.waves.task.handler

import java.io.InputStream

/**
 * 导入端口：`parse → validate → execute` 三阶段。
 *
 * - 校验是 contract 闸门：通过校验的数据默认可直接落库；`execute` 只处理运行时错误。
 * - 单行失败不阻塞后续行；`execute` 内不应再做本应在 `validate` 完成的检查。
 *
 * @param T 行模型类型。
 */
interface Importer<T> {

    /** 业务类型（如 "goods.sku"），HandlerRegistry 按 type 路由。 */
    val type: String

    /**
     * 1. 解析：xlsx → 行模型列表。
     * - 文件损坏 / 空文件 / POI 异常应抛出 → 整任务 FAILED。
     * - 表头一致性建议在此隐式校验，不一致抛 IllegalArgumentException。
     */
    fun parse(stream: InputStream): List<T>

    /**
     * 2. 校验：整体校验，返回违规列表（空 = 全部通过）。
     * 适用：文件内重复行、与已有数据冲突、字段格式、跨行一致性等。
     * 失败语义见 [Violation.fatal]。
     */
    fun validate(rows: List<T>): List<Violation>

    /**
     * 2.5 预检查（远端业务校验）：调数据源的保存前校验接口，与 validate 的分工是
     * 「表格式规则本地做、业务规则远端做」。executor 对 validate+precheck 的全部违规
     * 实行整单闸门（任意违规即不执行导入）。远端不可用时实现方自行降级（返回空），
     * 由 execute 阶段的保存前校验兜底。
     */
    fun precheck(rows: List<T>): List<Violation> = emptyList()

    /** 3. 执行：仅对校验通过的行调用，做实际服务调用。 */
    fun execute(item: T): ImportRowResult

    /** 可选：行业务键（首个 businessKey 列的值），行级明细与失败报告的可读标识。 */
    fun rowKey(item: T): String? = null

    /**
     * 可选：结果文件支持——返回表头（含追加的"失败原因"列）时，executor 改用
     * "原表 + 失败原因列" 的结果文件格式；null = 沿用旧版 5 列失败报告。
     */
    fun headerNames(): List<String>? = null

    /** 可选：某行的原表单元格（与 [headerNames] 去掉失败原因列后的列序一致）。 */
    fun rowCells(row: T): List<Any?>? = null
}
