package cc.miaooo.waves.order.security

import cc.miaooo.waves.common.security.BasePermission
import cc.miaooo.waves.common.security.LogicalMode
import cc.miaooo.waves.common.security.PermissionBinding

enum class OrderPermission(
    override val code: String,
    override val displayName: String,
    override val domain: String = "order",
    override val group: String,
) : BasePermission {
    SALES_READ("order:sales:read", "查看销售订单", group = "销售订单"),
    SALES_WRITE("order:sales:write", "创建与取消销售订单", group = "销售订单"),
    SALES_CONFIRM("order:sales:confirm", "确认销售订单", group = "销售订单"),
    FULFILLMENT_READ("order:fulfillment:read", "查看履约单", group = "履约单"),
    FULFILLMENT_WRITE("order:fulfillment:write", "管理与拣货履约单", group = "履约单"),
    PACKAGE_READ("order:package:read", "查看包裹", group = "包裹"),
    PACKAGE_WRITE("order:package:write", "打包与称重包裹", group = "包裹"),
    PACKAGE_HANDOVER("order:package:handover", "包裹交接物流", group = "包裹"),
}

@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
@PermissionBinding
annotation class RequirePermission(
    vararg val value: OrderPermission,
    val logical: LogicalMode = LogicalMode.ANY,
)
