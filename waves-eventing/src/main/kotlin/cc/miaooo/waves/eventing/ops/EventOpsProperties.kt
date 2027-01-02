package cc.miaooo.waves.eventing.ops

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "waves.eventing.ops")
class EventOpsProperties {
    /** 是否启用事件与死信运维 REST 接口。 */
    var enabled: Boolean = true

    /** 运维接口基础路径（为空时默认 `/api/ops/${spring.application.name:waves-service}`）。 */
    var basePath: String = ""

    /** 服务中文显示名（为空时回退至 `spring.application.name`）。 */
    var serviceLabel: String = ""
}
