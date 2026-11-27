package cc.miaooo.waves.transfer.security

import cc.miaooo.waves.common.security.BasePermission
import cc.miaooo.waves.common.security.LogicalMode
import cc.miaooo.waves.common.security.PermissionBinding

enum class TransferPermission(
    override val code: String,
    override val displayName: String,
    override val domain: String = "transfer",
    override val group: String,
) : BasePermission {
    PLAN_READ("transfer:plan:read", "查看调拨计划", group = "调拨计划"),
    PLAN_WRITE("transfer:plan:write", "管理调拨计划与额度", group = "调拨计划"),
    ORDER_READ("transfer:order:read", "查看调拨单与箱单", group = "调拨单"),
    ORDER_WRITE("transfer:order:write", "编辑与取消调拨单", group = "调拨单"),
    ORDER_CONFIRM("transfer:order:confirm", "确认调拨单", group = "调拨单"),
    FULFILLMENT_READ("transfer:fulfillment:read", "查看调拨履约", group = "调拨履约"),
    FULFILLMENT_WRITE("transfer:fulfillment:write", "管理调拨履约与装箱", group = "调拨履约"),
    FULFILLMENT_DISPATCH("transfer:fulfillment:dispatch", "调拨发运", group = "调拨履约"),
}

@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
@PermissionBinding
annotation class RequirePermission(
    vararg val value: TransferPermission,
    val logical: LogicalMode = LogicalMode.ANY,
)
