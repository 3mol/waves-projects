package cc.miaooo.waves.task.enum

/**
 * 任务状态机。
 *
 * - PENDING：已建任务，等执行器拾取
 * - RUNNING：执行器持有，processedRows 持续更新
 * - SUCCESS：全部成功
 * - FAILED：整任务失败（fatal 校验违规 / 执行异常 / 所有行失败）
 * - PARTIAL_SUCCESS：仅 IMPORT 可达，至少一行成功 + 至少一行失败
 * - CANCELLED：用户取消，终态
 */
enum class TaskStatus {
    PENDING,
    RUNNING,
    SUCCESS,
    FAILED,
    PARTIAL_SUCCESS,
    CANCELLED,
}
