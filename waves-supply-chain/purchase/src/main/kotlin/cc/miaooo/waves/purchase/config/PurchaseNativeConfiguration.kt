package cc.miaooo.waves.purchase.config

import cc.miaooo.waves.common.event.SourcingDraftImported
import cc.miaooo.waves.common.event.SourcingDraftImportedPayload
import cc.miaooo.waves.common.event.SourcingImportedSkuPayload
import cc.miaooo.waves.common.event.SourcingPriceTierPayload
import cc.miaooo.waves.common.event.SourcingSupplierPayload
import cc.miaooo.waves.common.security.BasePermissionProvider
import cc.miaooo.waves.purchase.dto.CreatePurchaseOrdersFromSkusRequest
import cc.miaooo.waves.purchase.dto.CreatePurchaseOrdersFromSkusResponse
import cc.miaooo.waves.purchase.dto.SkuQuoteBatchRequest
import cc.miaooo.waves.purchase.dto.SkuQuoteBatchResponse
import cc.miaooo.waves.purchase.dto.SkuQuoteItemRequest
import cc.miaooo.waves.purchase.dto.SkuQuoteItemResponse
import cc.miaooo.waves.purchase.dto.SkuSupplierResponse
import cc.miaooo.waves.purchase.dto.SupplierPriceTierDto
import cc.miaooo.waves.purchase.dto.UpsertSkuSupplierRequest
import cc.miaooo.waves.purchase.security.PurchasePermission
import org.springframework.aot.hint.BindingReflectionHintsRegistrar
import org.springframework.aot.hint.RuntimeHints
import org.springframework.aot.hint.RuntimeHintsRegistrar
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.ImportRuntimeHints

/**
 * `waves-purchase` Native Image 适配配置：
 * - 通过 [BasePermissionProvider] 显式提供权限枚举，避免 Native 下依赖运行时 classpath 扫描；
 * - 通过 [PurchaseRuntimeHints] 为权限枚举注册反射绑定元数据。
 */
@Configuration(proxyBeanMethods = false)
@ImportRuntimeHints(PurchaseRuntimeHints::class)
class PurchaseNativeConfiguration {

    @Bean
    fun purchasePermissionProvider(): BasePermissionProvider =
        BasePermissionProvider { PurchasePermission.entries }
}

class PurchaseRuntimeHints : RuntimeHintsRegistrar {

    override fun registerHints(hints: RuntimeHints, classLoader: ClassLoader?) {
        BindingReflectionHintsRegistrar().registerReflectionHints(
            hints.reflection(),
            PurchasePermission::class.java,
            SourcingDraftImported::class.java,
            SourcingDraftImportedPayload::class.java,
            SourcingSupplierPayload::class.java,
            SourcingPriceTierPayload::class.java,
            SourcingImportedSkuPayload::class.java,
            SupplierPriceTierDto::class.java,
            UpsertSkuSupplierRequest::class.java,
            SkuSupplierResponse::class.java,
            SkuQuoteItemRequest::class.java,
            SkuQuoteBatchRequest::class.java,
            SkuQuoteItemResponse::class.java,
            SkuQuoteBatchResponse::class.java,
            CreatePurchaseOrdersFromSkusRequest::class.java,
            CreatePurchaseOrdersFromSkusResponse::class.java,
        )
    }
}
