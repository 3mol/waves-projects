package cc.miaooo.waves.base.security

import cc.miaooo.waves.common.security.BasePermission
import cc.miaooo.waves.common.security.LogicalMode
import cc.miaooo.waves.common.security.PermissionBinding

enum class BaseDomainPermission(
    override val code: String,
    override val displayName: String,
    override val domain: String = "base",
    override val group: String,
) : BasePermission {
    DICT_READ("base:dict:read", "查看数据字典", group = "数据字典"),
    DICT_WRITE("base:dict:write", "管理数据字典", group = "数据字典"),
    SHOP_READ("base:shop:read", "查看店铺主数据", group = "店铺管理"),
    SHOP_WRITE("base:shop:write", "管理店铺主数据", group = "店铺管理"),
    EXCHANGE_RATE_READ("base:exchange_rate:read", "查看汇率主数据", group = "汇率管理"),
    EXCHANGE_RATE_WRITE("base:exchange_rate:write", "管理汇率主数据", group = "汇率管理"),
    ASSET_READ("base:asset:read", "查看素材资产", group = "素材管理"),
    ASSET_WRITE("base:asset:write", "上传与管理素材资产", group = "素材管理"),
}

@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
@PermissionBinding
annotation class RequirePermission(
    vararg val value: BaseDomainPermission,
    val logical: LogicalMode = LogicalMode.ANY,
)
