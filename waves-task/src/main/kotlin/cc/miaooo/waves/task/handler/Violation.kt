package cc.miaooo.waves.task.handler

/**
 * 单条校验违规。
 *
 * @property rowIndex 原文件行号（数据起始行=2，表头=1）；批级问题=-1。
 * @property field 出错字段名，批级问题可空。
 * @property reason 人可读的原因。
 * @property fatal true=整任务 FAILED；false=仅该行跳过 execute。
 * @property kind 违规类别：LOCAL=本地格式/必填、UNIQUE=表内联合唯一、REMOTE=远端业务校验。
 */
data class Violation(
    val rowIndex: Int,
    val field: String?,
    val reason: String,
    val fatal: Boolean,
    val kind: String = KIND_LOCAL,
) {
    companion object {
        const val KIND_LOCAL = "LOCAL"
        const val KIND_UNIQUE = "UNIQUE"
        const val KIND_REMOTE = "REMOTE"
    }
}
