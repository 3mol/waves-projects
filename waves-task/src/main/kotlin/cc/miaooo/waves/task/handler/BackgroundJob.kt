package cc.miaooo.waves.task.handler

/**
 * 后台任务端口。无文件、无行级概念，整任务 SUCCESS / FAILED。
 */
interface BackgroundJob {

    /** 业务类型（如 "settlement.batch"）。 */
    val type: String

    fun run(params: Map<String, String>): JobResult
}
