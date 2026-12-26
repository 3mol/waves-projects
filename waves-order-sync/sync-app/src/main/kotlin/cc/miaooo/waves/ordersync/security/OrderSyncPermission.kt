package cc.miaooo.waves.ordersync.security

import cc.miaooo.waves.common.security.BasePermission
import cc.miaooo.waves.common.security.LogicalMode
import cc.miaooo.waves.common.security.PermissionBinding

enum class OrderSyncPermission(
    override val code: String,
    override val displayName: String,
    override val domain: String = "order",
    override val group: String,
) : BasePermission {
    SYNC_READ("order:sync:read", "查看平台同步状态", group = "平台同步"),
    SYNC_TRIGGER("order:sync:trigger", "手动触发平台拉单/拉商品", group = "平台同步"),
    SYNC_DOCUMENT_READ("order:sync:document:read", "查看外部原始文档", group = "平台同步"),
    SYNC_REPLAY("order:sync:replay", "重放外部原始文档", group = "平台同步"),
    INVENTORY_REPORT_READ("order:sync:inventory_report:read", "查看可售库存上报状态与台账", group = "可售库存上报"),
    INVENTORY_REPORT_WRITE("order:sync:inventory_report:write", "管理可售库存上报配置", group = "可售库存上报"),
    SYNC_WRITEBACK_READ("order:sync:writeback:read", "查看物流与取消单回写台账", group = "平台回写"),
    SYNC_WRITEBACK_WRITE("order:sync:writeback:write", "重试物流与取消单回写", group = "平台回写"),
}

@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
@PermissionBinding
annotation class RequirePermission(
    vararg val value: OrderSyncPermission,
    val logical: LogicalMode = LogicalMode.ANY,
)
