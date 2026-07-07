package cc.miaooo.waves.task.dto

import cc.miaooo.waves.task.entity.Task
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

data class TaskResponse(
    val taskCode: String,
    val type: String,
    val category: TaskCategory,
    val status: TaskStatus,
    val inputFileUrl: String?,
    val outputFileUrl: String?,
    val paramsJson: String,
    val totalRows: Int,
    val processedRows: Int,
    val failedRows: Int,
    val startedAt: LocalDateTime?,
    val finishedAt: LocalDateTime?,
    val errorMessage: String?,
) {
    companion object {
        fun from(task: Task): TaskResponse = TaskResponse(
            taskCode = task.taskCode,
            type = task.type,
            category = task.category,
            status = task.status,
            inputFileUrl = task.inputFileUrl,
            outputFileUrl = task.outputFileUrl,
            paramsJson = task.paramsJson,
            totalRows = task.totalRows,
            processedRows = task.processedRows,
            failedRows = task.failedRows,
            startedAt = task.startedAt,
            finishedAt = task.finishedAt,
            errorMessage = task.errorMessage,
        )
    }
}
