package cc.miaooo.waves.logistics.security

import cc.miaooo.waves.common.security.BasePermission
import cc.miaooo.waves.common.security.LogicalMode
import cc.miaooo.waves.common.security.PermissionBinding

enum class LogisticsPermission(
    override val code: String,
    override val displayName: String,
    override val domain: String = "logistics",
    override val group: String,
) : BasePermission {
    CHANNEL_READ("logistics:channel:read", "查看物流渠道", group = "物流渠道"),
    CHANNEL_WRITE("logistics:channel:write", "管理物流渠道", group = "物流渠道"),
    FREIGHT_READ("logistics:freight:read", "查看运费模板与试算", group = "运费模板"),
    FREIGHT_WRITE("logistics:freight:write", "管理运费模板", group = "运费模板"),
    SHIPMENT_READ("logistics:shipment:read", "查看运单与货件", group = "运单与货件"),
    SHIPMENT_WRITE("logistics:shipment:write", "管理运单与发运签收", group = "运单与货件"),
}

@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
@PermissionBinding
annotation class RequirePermission(
    vararg val value: LogisticsPermission,
    val logical: LogicalMode = LogicalMode.ANY,
)
