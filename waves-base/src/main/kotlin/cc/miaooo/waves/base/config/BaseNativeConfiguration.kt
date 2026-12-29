package cc.miaooo.waves.base.config

import cc.miaooo.waves.base.dto.ConfirmUploadRequest
import cc.miaooo.waves.base.dto.CreateShopRequest
import cc.miaooo.waves.base.dto.MediaAssetResponse
import cc.miaooo.waves.base.dto.PresignUploadRequest
import cc.miaooo.waves.base.dto.PresignUploadResponse
import cc.miaooo.waves.base.dto.ShopResponse
import cc.miaooo.waves.base.dto.StorageRuntimeInfoResponse
import cc.miaooo.waves.base.dto.UpdateShopRequest
import cc.miaooo.waves.base.entity.AssetBizScope
import cc.miaooo.waves.base.entity.AssetStatus
import cc.miaooo.waves.base.entity.AssetType
import cc.miaooo.waves.base.entity.AssetVisibility
import cc.miaooo.waves.base.entity.MediaAsset
import cc.miaooo.waves.base.entity.Shop
import cc.miaooo.waves.base.security.BaseDomainPermission
import cc.miaooo.waves.base.service.ShopService
import cc.miaooo.waves.common.security.BasePermissionProvider
import cc.miaooo.waves.common.storage.LocalStorageProperties
import cc.miaooo.waves.common.storage.S3StorageProperties
import cc.miaooo.waves.common.storage.WavesStorageProperties
import org.springframework.aot.hint.BindingReflectionHintsRegistrar
import org.springframework.aot.hint.MemberCategory
import org.springframework.aot.hint.RuntimeHints
import org.springframework.aot.hint.RuntimeHintsRegistrar
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.ImportRuntimeHints

/**
 * `waves-base` Native Image 适配配置：
 * - 通过 [BasePermissionProvider] 显式提供权限枚举，避免 Native 下依赖运行时 classpath 扫描；
 * - 通过 [BaseRuntimeHints] 为权限枚举、店铺多态配置及素材中心实体/DTO/配置属性注册反射绑定元数据。
 */
@Configuration(proxyBeanMethods = false)
@ImportRuntimeHints(BaseRuntimeHints::class)
class BaseNativeConfiguration {

    @Bean
    fun basePermissionProvider(): BasePermissionProvider =
        BasePermissionProvider { BaseDomainPermission.entries }
}

class BaseRuntimeHints : RuntimeHintsRegistrar {

    override fun registerHints(hints: RuntimeHints, classLoader: ClassLoader?) {
        BindingReflectionHintsRegistrar().registerReflectionHints(
            hints.reflection(),
            BaseDomainPermission::class.java,
            Shop::class.java,
            CreateShopRequest::class.java,
            UpdateShopRequest::class.java,
            ShopResponse::class.java,
            MediaAsset::class.java,
            AssetType::class.java,
            AssetVisibility::class.java,
            AssetBizScope::class.java,
            AssetStatus::class.java,
            MediaAssetResponse::class.java,
            PresignUploadRequest::class.java,
            PresignUploadResponse::class.java,
            ConfirmUploadRequest::class.java,
            StorageRuntimeInfoResponse::class.java,
            WavesStorageProperties::class.java,
            LocalStorageProperties::class.java,
            S3StorageProperties::class.java,
        )
        // ShopService 存在多构造函数，显式注册构造函数反射元数据避免 Native 下 kotlin-reflect 失败。
        hints.reflection().registerType(
            ShopService::class.java,
            MemberCategory.INVOKE_DECLARED_CONSTRUCTORS,
            MemberCategory.INTROSPECT_DECLARED_CONSTRUCTORS,
        )
    }
}
