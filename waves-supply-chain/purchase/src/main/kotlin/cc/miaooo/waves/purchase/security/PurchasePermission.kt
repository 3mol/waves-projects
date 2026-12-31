package cc.miaooo.waves.purchase.security

import cc.miaooo.waves.common.security.BasePermission
import cc.miaooo.waves.common.security.LogicalMode
import cc.miaooo.waves.common.security.PermissionBinding

enum class PurchasePermission(
    override val code: String,
    override val displayName: String,
    override val domain: String = "purchase",
    override val group: String,
) : BasePermission {
    SUPPLIER_READ("purchase:supplier:read", "查看供应商", group = "供应商"),
    SUPPLIER_WRITE("purchase:supplier:write", "管理供应商", group = "供应商"),
    ORDER_READ("purchase:order:read", "查看采购单与分析", group = "采购单"),
    ORDER_WRITE("purchase:order:write", "编辑与提交采购单", group = "采购单"),
    ORDER_CONFIRM("purchase:order:confirm", "确认与发运采购单", group = "采购单"),
    ORDER_CANCEL("purchase:order:cancel", "取消采购单", group = "采购单"),
    RECEIVE_READ("purchase:receive:read", "查看收货单", group = "收货单"),
    RECEIVE_WRITE("purchase:receive:write", "创建收货单", group = "收货单"),
    RECEIVE_CONFIRM("purchase:receive:confirm", "确认收货单", group = "收货单"),
    RETURN_READ("purchase:return:read", "查看采购退货单", group = "采购退货"),
    RETURN_WRITE("purchase:return:write", "管理采购退货单", group = "采购退货"),
    RETURN_CONFIRM("purchase:return:confirm", "确认采购退货单", group = "采购退货"),
    // 阶段 3 第 3 站财务职责分离（SoD）：查看成本、录入与分摊、过账与红冲三权分立
    COST_READ("purchase:cost:read", "查看采购成本与调账", group = "采购成本"),
    COST_WRITE("purchase:cost:write", "录入与分摊采购成本", group = "采购成本"),
    COST_ADJUST("purchase:cost:adjust", "过账与红冲采购调账", group = "采购成本"),
}

@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
@PermissionBinding
annotation class RequirePermission(
    vararg val value: PurchasePermission,
    val logical: LogicalMode = LogicalMode.ANY,
)
