package cc.miaooo.waves.task.handler

/**
 * 单条校验违规。
 *
 * @property rowIndex 原文件行号（数据起始行=2，表头=1）；批级问题=-1。
 * @property field 出错字段名，批级问题可空。
 * @property reason 人可读的原因。
 * @property fatal true=整任务 FAILED；false=仅该行跳过 execute。
 */
data class Violation(
    val rowIndex: Int,
    val field: String?,
    val reason: String,
    val fatal: Boolean,
)
