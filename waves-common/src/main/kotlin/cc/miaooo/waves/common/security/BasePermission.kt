package cc.miaooo.waves.common.security

/**
 * 全仓统一的声明式权限抽象契约，由各业务服务在本地定义 4 字段强类型枚举并实现本接口。
 *
 * 在 IDE 中对 [BasePermission] 查看实现类 / 类型层次，即可直接定位所有微服务上报的子枚举。
 */
interface BasePermission {
    /** 三段式唯一权限编码，格式 `{domain}:{resource}:{action}`，如 `purchase:order:confirm`。 */
    val code: String

    /** 前端权限树展示的中文名称，如 `确认采购单`。 */
    val displayName: String

    /** 一级业务域标识，如 `purchase`、`goods`、`iam`。 */
    val domain: String

    /** 二级功能分组名称，如 `采购单`、`商品`。 */
    val group: String

    fun toMetadata(): PermissionMetadata = PermissionMetadata(
        code = code,
        displayName = displayName,
        domain = domain,
        group = group,
    )
}

data class PermissionMetadata(
    val code: String,
    val displayName: String,
    val domain: String,
    val group: String,
)

enum class LogicalMode {
    ANY,
    AND,
}

/**
 * 元注解：标注在各业务服务自定义的 `@RequirePermission` 注解上，
 * 使 [PermissionInterceptor] 与 [PermissionReporter] 能在零耦合业务枚举的前提下完成鉴权与自动上报。
 */
@Target(AnnotationTarget.ANNOTATION_CLASS)
@Retention(AnnotationRetention.RUNTIME)
annotation class PermissionBinding

/**
 * 标记无需登录即可访问的 Controller 类或方法。
 *
 * 注意：对外暴露的无登录接口需同时配置在网关 `waves.gateway.auth.white-list-paths`
 * 与下游 `waves.auth.public-paths` 中，以便 `AuthContextFilter` 放行未登录请求。
 */
@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
annotation class PublicEndpoint

/**
 * 标记仅需已登录即可访问（不要求特定细分权限编码）的 Controller 类或方法，
 * 例如 `GET /api/auth/me`、`PUT /api/auth/password`。
 */
@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
annotation class AuthenticatedOnly

/**
 * 基于角色编码的兜底访问控制注解。
 */
@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
annotation class RequireRole(
    vararg val value: String,
    val logical: LogicalMode = LogicalMode.ANY,
)

/**
 * 可选扩展点：若业务服务存在纯前端菜单等未绑定在 Controller 注解上的权限，可通过此接口补充声明上报。
 */
fun interface BasePermissionProvider {
    fun permissions(): List<BasePermission>
}
