package cc.miaooo.waves.goods.security

import cc.miaooo.waves.common.security.BasePermission
import cc.miaooo.waves.common.security.LogicalMode
import cc.miaooo.waves.common.security.PermissionBinding

enum class GoodsPermission(
    override val code: String,
    override val displayName: String,
    override val domain: String = "goods",
    override val group: String,
) : BasePermission {
    ITEM_READ("goods:item:read", "查看商品", group = "商品"),
    ITEM_WRITE("goods:item:write", "管理商品", group = "商品"),
    SPU_READ("goods:spu:read", "查看SPU", group = "SPU"),
    SPU_WRITE("goods:spu:write", "管理SPU", group = "SPU"),
    SKU_READ("goods:sku:read", "查看SKU", group = "SKU"),
    SKU_WRITE("goods:sku:write", "管理SKU", group = "SKU"),
    CATEGORY_READ("goods:category:read", "查看类目", group = "类目"),
    CATEGORY_WRITE("goods:category:write", "管理类目", group = "类目"),
    ATTR_READ("goods:attr:read", "查看属性与属性组", group = "属性"),
    ATTR_WRITE("goods:attr:write", "管理属性与属性组", group = "属性"),
    SOURCING_READ("goods:sourcing:read", "查看货源采集", group = "货源采集"),
    SOURCING_WRITE("goods:sourcing:write", "管理货源采集", group = "货源采集"),
}

@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
@PermissionBinding
annotation class RequirePermission(
    vararg val value: GoodsPermission,
    val logical: LogicalMode = LogicalMode.ANY,
)
