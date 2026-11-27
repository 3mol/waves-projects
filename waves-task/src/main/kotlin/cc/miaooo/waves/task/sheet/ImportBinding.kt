package cc.miaooo.waves.task.sheet

import org.springframework.stereotype.Component

/**
 * 导入绑定：行 bean（[SheetModel] type）↔ save 接口的对接配置。
 *
 * 解耦的核心：导入框架只认这份配置，不认任何具体 save 接口；对接新业务
 * = 声明一个 `@SheetModel` bean + 一个 `ImportBinding` bean，框架代码零改动。
 * 字段映射不需要单独配——[SheetField.target] 已声明属性在请求体中的 JSON path。
 */
data class ImportBinding(
    /** 对应 @SheetModel.type。 */
    val type: String,
    /** save 接口：方法 + path（经网关的业务路径，如 "/api/sku"）。 */
    val endpoint: Endpoint,
    /** 保存前校验接口（导入预检查用）：POST {"items":[save请求体数组]} → data:[{ok,message?}] 与 items 等长同序。 */
    val validateEndpoint: Endpoint? = null,
    /** 模板级防越权所需业务权限编码（如 "goods:sku:write"）。 */
    val requiredPermission: String? = null,
) {
    data class Endpoint(
        val method: String,   // POST / PUT（首期只用 POST）
        val path: String,
    )
}

/**
 * 绑定注册表：收集所有 [ImportBinding] bean。业务方以 `@Bean` 声明。
 */
@Component
class ImportBindingRegistry(bindings: List<ImportBinding>) {

    private val byType: Map<String, ImportBinding> = bindings.associateBy { it.type }

    fun get(type: String): ImportBinding? = byType[type]

    fun require(type: String): ImportBinding =
        byType[type] ?: error("ImportBinding 未注册: $type")
}
