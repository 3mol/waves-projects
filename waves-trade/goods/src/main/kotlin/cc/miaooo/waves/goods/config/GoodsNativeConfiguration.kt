package cc.miaooo.waves.goods.config

import cc.miaooo.waves.common.security.BasePermissionProvider
import cc.miaooo.waves.goods.publish.dto.PrecheckChannelSnapshot
import cc.miaooo.waves.goods.publish.dto.PrecheckSpuListingRequest
import cc.miaooo.waves.goods.publish.dto.PublishChannelConfigDto
import cc.miaooo.waves.goods.publish.dto.PublishIssueScope
import cc.miaooo.waves.goods.publish.dto.PublishIssueSeverity
import cc.miaooo.waves.goods.publish.dto.PublishOptionDto
import cc.miaooo.waves.goods.publish.dto.PublishPrecheckResponse
import cc.miaooo.waves.goods.publish.dto.PublishPriceDto
import cc.miaooo.waves.goods.publish.dto.PublishValidationIssue
import cc.miaooo.waves.goods.publish.dto.PublishVariantDto
import cc.miaooo.waves.goods.publish.dto.SaveSpuListingRequest
import cc.miaooo.waves.goods.publish.dto.SpuChannelListingResponse
import cc.miaooo.waves.goods.publish.dto.SpuPublishLogResponse
import cc.miaooo.waves.goods.security.GoodsPermission
import org.springframework.aot.hint.BindingReflectionHintsRegistrar
import org.springframework.aot.hint.RuntimeHints
import org.springframework.aot.hint.RuntimeHintsRegistrar
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.ImportRuntimeHints

/**
 * `waves-goods` Native Image 适配配置：
 * - 通过 [BasePermissionProvider] 显式提供权限枚举，避免 Native 下依赖运行时 classpath 扫描；
 * - 通过 [GoodsRuntimeHints] 为权限枚举注册反射绑定元数据。
 */
@Configuration(proxyBeanMethods = false)
@ImportRuntimeHints(GoodsRuntimeHints::class)
class GoodsNativeConfiguration {

    @Bean
    fun goodsPermissionProvider(): BasePermissionProvider =
        BasePermissionProvider { GoodsPermission.entries }
}

class GoodsRuntimeHints : RuntimeHintsRegistrar {

    override fun registerHints(hints: RuntimeHints, classLoader: ClassLoader?) {
        BindingReflectionHintsRegistrar().registerReflectionHints(
            hints.reflection(),
            GoodsPermission::class.java,
            PublishOptionDto::class.java,
            PublishPriceDto::class.java,
            PublishChannelConfigDto::class.java,
            PublishVariantDto::class.java,
            SaveSpuListingRequest::class.java,
            PrecheckChannelSnapshot::class.java,
            PrecheckSpuListingRequest::class.java,
            PublishIssueSeverity::class.java,
            PublishIssueScope::class.java,
            PublishValidationIssue::class.java,
            PublishPrecheckResponse::class.java,
            SpuChannelListingResponse::class.java,
            SpuPublishLogResponse::class.java,
        )
    }
}
