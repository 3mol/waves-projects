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
    CREDIT_TERM_READ("settlement:credit_term:read", "查看往来账期", group = "账期管理"),
    CREDIT_TERM_WRITE("settlement:credit_term:write", "维护往来账期", group = "账期管理"),
    RECON_READ("settlement:reconciliation:read", "查看对账单", group = "对账管理"),
    RECON_WRITE("settlement:reconciliation:write", "创建与核销对账单", group = "对账管理"),
    RECON_CONFIRM("settlement:reconciliation:confirm", "确认对账单", group = "对账管理"),
    REPORT_EXPORT("settlement:report:export", "导出财务结算报表", group = "报表导出"),
}

@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
@PermissionBinding
annotation class RequirePermission(
    vararg val value: SettlementPermission,
    val logical: LogicalMode = LogicalMode.ANY,
)
