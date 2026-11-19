package cc.miaooo.waves.task.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.task.enum.RowStatus
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Index
import jakarta.persistence.Table

/**
 * 导入任务的行级明细：一行数据在预检查与执行阶段的实时状态，前端轮询展示。
 *
 * @property taskId 所属任务 id（不做外键，与 task 表 V1 风格一致；删除任务时级联清理）。
 * @property rowIndex Excel 行号（表头=1，数据从 2 起）——与导入任务 xlsx 行号同源。
 * @property rowKey 业务键（首个 businessKey 列的值），明细列表的可读标识。
 * @property status 行级状态。
 * @property stage 产生当前状态的阶段：VALIDATE / PRECHECK / EXECUTE。
 * @property errorMessage SKIPPED/FAILED 时的原因。
 * @property payload 该行原始数据（header→value 的 JSON）——失败行编辑重导的数据来源。
 */
@Entity
@Table(
    name = "task_row_result",
    indexes = [
        Index(name = "uk_trr_task_row", columnList = "task_id, row_index", unique = true),
        Index(name = "idx_trr_task_id", columnList = "task_id"),
    ],
)
class TaskRowResult : BaseEntity() {

    @Column(name = "task_id", nullable = false)
    var taskId: Long = 0

    @Column(name = "row_index", nullable = false)
    var rowIndex: Int = 0

    @Column(name = "row_key", length = 255)
    var rowKey: String? = null

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    var status: RowStatus = RowStatus.PENDING

    @Column(name = "stage", length = 32)
    var stage: String? = null

    @Column(name = "error_message", length = 1024)
    var errorMessage: String? = null

    // 行数据 JSON（1000 行上限 × 每行数百字节），默认 varchar(255) 装不下，必须显式 text
    @Column(name = "payload", columnDefinition = "text")
    var payload: String? = null
}
