package cc.miaooo.waves.task.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.task.enum.TaskCategory
import cc.miaooo.waves.task.enum.TaskStatus
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Index
import jakarta.persistence.Table
import java.time.LocalDateTime

/**
 * 任务聚合根。
 *
 * @property taskCode 业务编码，幂等键。
 * @property type handler type，路由到具体业务实现（如 "goods.sku"）。
 * @property category 任务类别，决定执行器选择。
 * @property status 当前状态。
 * @property inputFileUrl 上传的 xlsx（IMPORT）。
 * @property outputFileUrl 产物 xlsx（EXPORT SUCCESS）或失败报告（IMPORT 失败时）。
 * @property paramsJson 业务参数（EXPORT 查询参数 / BACKGROUND 任务参数）。
 * @property totalRows 总行数；BACKGROUND = 0。
 * @property processedRows 已处理行数（IMPORT/EXPORT 每行 +1）。
 * @property failedRows 失败行数。
 * @property startedAt 执行开始时间。
 * @property finishedAt 执行结束时间。
 * @property errorMessage FAILED 时记录异常摘要。
 * @property cancelledBy CANCELLED 时记录取消人。
 */
@Entity
@Table(
    name = "task",
    indexes = [
        Index(name = "idx_task_code", columnList = "task_code", unique = true),
        Index(name = "idx_task_status", columnList = "status"),
        Index(name = "idx_task_category", columnList = "category"),
    ],
)
class Task : BaseEntity() {

    @Column(name = "task_code", nullable = false, length = 64, unique = true)
    var taskCode: String = ""

    @Column(name = "type", nullable = false, length = 64)
    var type: String = ""

    @Enumerated(EnumType.STRING)
    @Column(name = "category", nullable = false, length = 32)
    var category: TaskCategory = TaskCategory.IMPORT

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    var status: TaskStatus = TaskStatus.PENDING

    @Column(name = "input_file_url", length = 512)
    var inputFileUrl: String? = null

    /** 导入的原始文件名（审计溯源：multipart 上传取 originalFilename，import-rows 为生成名）。 */
    @Column(name = "input_file_name", length = 255)
    var inputFileName: String? = null

    @Column(name = "output_file_url", length = 512)
    var outputFileUrl: String? = null

    @Column(name = "params_json", nullable = false, length = 4000)
    var paramsJson: String = ""

    @Column(name = "total_rows", nullable = false)
    var totalRows: Int = 0

    @Column(name = "processed_rows", nullable = false)
    var processedRows: Int = 0

    @Column(name = "failed_rows", nullable = false)
    var failedRows: Int = 0

    @Column(name = "started_at")
    var startedAt: LocalDateTime? = null

    @Column(name = "finished_at")
    var finishedAt: LocalDateTime? = null

    @Column(name = "error_message", length = 1024)
    var errorMessage: String? = null

    @Column(name = "cancelled_by", length = 64)
    var cancelledBy: String? = null

    val isTerminal: Boolean
        get() = status == TaskStatus.SUCCESS ||
            status == TaskStatus.FAILED ||
            status == TaskStatus.PARTIAL_SUCCESS ||
            status == TaskStatus.CANCELLED
}
