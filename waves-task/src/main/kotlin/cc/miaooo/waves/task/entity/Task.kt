package cc.miaooo.waves.task.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.task.enum.TaskCategory
import cc.miaooo.waves.task.enum.TaskStatus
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
class Task : BaseEntity() {

    var taskCode: String = ""

    var type: String = ""

    var category: TaskCategory = TaskCategory.IMPORT

    var status: TaskStatus = TaskStatus.PENDING

    var inputFileUrl: String? = null

    var outputFileUrl: String? = null

    var paramsJson: String = ""

    var totalRows: Int = 0

    var processedRows: Int = 0

    var failedRows: Int = 0

    var startedAt: LocalDateTime? = null

    var finishedAt: LocalDateTime? = null

    var errorMessage: String? = null

    var cancelledBy: String? = null

    val isTerminal: Boolean
        get() = status == TaskStatus.SUCCESS ||
            status == TaskStatus.FAILED ||
            status == TaskStatus.PARTIAL_SUCCESS ||
            status == TaskStatus.CANCELLED
}
