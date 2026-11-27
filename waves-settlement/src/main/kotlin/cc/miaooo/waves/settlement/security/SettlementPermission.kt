package cc.miaooo.waves.settlement.security

import cc.miaooo.waves.common.security.BasePermission
import cc.miaooo.waves.common.security.LogicalMode
import cc.miaooo.waves.common.security.PermissionBinding

enum class SettlementPermission(
    override val code: String,
    override val displayName: String,
    override val domain: String = "settlement",
    override val group: String,
) : BasePermission {
    ITEM_READ("settlement:item:read", "查看结算明细", group = "结算明细"),
    ITEM_WRITE("settlement:item:write", "创建结算明细", group = "结算明细"),
    ORDER_READ("settlement:order:read", "查看结算单", group = "结算单"),
    ORDER_WRITE("settlement:order:write", "创建与对账结算单", group = "结算单"),
    ORDER_CONFIRM("settlement:order:confirm", "确认与关闭结算单", group = "结算单"),
    PAYMENT_READ("settlement:payment:read", "查看付款记录", group = "付款记录"),
    PAYMENT_WRITE("settlement:payment:write", "登记付款记录", group = "付款记录"),
}

@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
@PermissionBinding
annotation class RequirePermission(
    vararg val value: SettlementPermission,
    val logical: LogicalMode = LogicalMode.ANY,
)
