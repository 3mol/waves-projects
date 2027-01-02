package cc.miaooo.waves.task.dto

import cc.miaooo.waves.task.entity.Task
import cc.miaooo.waves.task.entity.TaskRowResult
import cc.miaooo.waves.task.enum.RowStatus
import cc.miaooo.waves.task.enum.TaskCategory
import cc.miaooo.waves.task.enum.TaskStatus
import java.time.LocalDateTime

data class CreateImportTaskRequest(
    val type: String,
    val paramsJson: String = "",
)

data class CreateExportTaskRequest(
    val type: String,
    val paramsJson: String = "",
)

data class CreateBackgroundTaskRequest(
    val type: String,
    val paramsJson: String = "",
)

data class TaskRowResponse(
    /** Excel 行号（表头=1，数据从 2 起），前端按行号对位表格行。 */
    val rowIndex: Int,
    val rowKey: String?,
    val status: RowStatus,
    /** 产生当前状态的阶段：VALIDATE / PRECHECK / EXECUTE。 */
    val stage: String?,
    val errorMessage: String?,
    /** 该行原始数据（header→value 的 JSON），失败行编辑重导的数据来源。 */
    val payload: String?,
) {
    companion object {
        fun from(row: TaskRowResult): TaskRowResponse = TaskRowResponse(
            rowIndex = row.rowIndex,
            rowKey = row.rowKey,
            status = row.status,
            stage = row.stage,
            errorMessage = row.errorMessage,
            payload = row.payload,
        )
    }
}

data class TaskResponse(
    val taskCode: String,
    val type: String,
    val category: TaskCategory,
    val status: TaskStatus,
    val inputFileUrl: String?,
    val inputFileName: String?,
    val outputFileUrl: String?,
    val paramsJson: String,
    val totalRows: Int,
    val processedRows: Int,
    val failedRows: Int,
    val startedAt: LocalDateTime?,
    val finishedAt: LocalDateTime?,
    val errorMessage: String?,
    val createdAt: LocalDateTime = LocalDateTime.now(),
    val updatedAt: LocalDateTime = LocalDateTime.now(),
) {
    companion object {
        fun from(task: Task): TaskResponse = TaskResponse(
            taskCode = task.taskCode,
            type = task.type,
            category = task.category,
            status = task.status,
            inputFileUrl = task.inputFileUrl,
            inputFileName = task.inputFileName,
            outputFileUrl = task.outputFileUrl,
            paramsJson = task.paramsJson,
            totalRows = task.totalRows,
            processedRows = task.processedRows,
            failedRows = task.failedRows,
            startedAt = task.startedAt,
            finishedAt = task.finishedAt,
            errorMessage = task.errorMessage,
            createdAt = task.createdAt,
            updatedAt = task.updatedAt,
        )
    }
}
