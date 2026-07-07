package cc.miaooo.waves.task.handler

/**
 * 单行 execute 结果。`rowIndex`/`raw` 由 executor 框架自动写入报告，handler 不用关心。
 */
sealed class ImportRowResult {
    /** @param id 业务键（如 skuCode / orderCode），便于审计。 */
    data class Success(val id: String) : ImportRowResult()

    /** @param reason 人可读的失败原因。 */
    data class Failure(val reason: String) : ImportRowResult()
}
