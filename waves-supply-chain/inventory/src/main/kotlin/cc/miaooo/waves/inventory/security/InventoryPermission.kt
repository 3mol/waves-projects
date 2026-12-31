package cc.miaooo.waves.inventory.security

import cc.miaooo.waves.common.security.BasePermission
import cc.miaooo.waves.common.security.LogicalMode
import cc.miaooo.waves.common.security.PermissionBinding

enum class InventoryPermission(
    override val code: String,
    override val displayName: String,
    override val domain: String = "inventory",
    override val group: String,
) : BasePermission {
    STOCK_READ("inventory:stock:read", "查看库存与流水", group = "库存"),
    STOCK_ADJUST("inventory:stock:adjust", "调整与质检管控库存", group = "库存"),
    WAREHOUSE_READ("inventory:warehouse:read", "查看仓库", group = "仓库"),
    WAREHOUSE_WRITE("inventory:warehouse:write", "管理仓库", group = "仓库"),
    INBOUND_READ("inventory:inbound:read", "查看入库单", group = "入库单"),
    INBOUND_WRITE("inventory:inbound:write", "创建入库单", group = "入库单"),
    INBOUND_CONFIRM("inventory:inbound:confirm", "确认入库单", group = "入库单"),
    OUTBOUND_READ("inventory:outbound:read", "查看出库单", group = "出库单"),
    OUTBOUND_WRITE("inventory:outbound:write", "创建与取消出库单", group = "出库单"),
    OUTBOUND_CONFIRM("inventory:outbound:confirm", "确认出库单", group = "出库单"),
    SHOP_RULE_READ("inventory:shop_rule:read", "查看店铺库存规则", group = "店铺库存规则"),
    SHOP_RULE_WRITE("inventory:shop_rule:write", "管理店铺库存规则", group = "店铺库存规则"),
    CHANNEL_READ("inventory:channel:read", "查看渠道中央/逻辑/可售库存", group = "渠道库存"),
    CHANNEL_RECONCILE("inventory:channel:reconcile", "触发渠道库存重算与对账", group = "渠道库存"),
    COST_READ("inventory:cost:read", "查看存货成本台账与快照", group = "存货成本"),
    COST_ADJUST("inventory:cost:adjust", "执行存货成本红冲蓝减与重估", group = "存货成本"),
    COST_RECALCULATE("inventory:cost:recalculate", "重放成本投影与月结关账", group = "存货成本"),
    COST_AUDIT("inventory:cost:audit", "查看与验签存货成本审计链", group = "存货成本"),
}

@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
@PermissionBinding
annotation class RequirePermission(
    vararg val value: InventoryPermission,
    val logical: LogicalMode = LogicalMode.ANY,
)
