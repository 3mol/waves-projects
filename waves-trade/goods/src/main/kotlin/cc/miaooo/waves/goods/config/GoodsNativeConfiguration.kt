package cc.miaooo.waves.goods.config

import cc.miaooo.waves.common.event.SourcingDraftImported
import cc.miaooo.waves.common.event.SourcingDraftImportedPayload
import cc.miaooo.waves.common.event.SourcingImportedSkuPayload
import cc.miaooo.waves.common.event.SourcingPriceTierPayload
import cc.miaooo.waves.common.event.SourcingSupplierPayload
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
import cc.miaooo.waves.goods.sourcing.dto.CreateSourcingJobRequest
import cc.miaooo.waves.goods.sourcing.dto.PriceTierDto
import cc.miaooo.waves.goods.sourcing.dto.SourcingAttributeDto
import cc.miaooo.waves.goods.sourcing.dto.SourcingDraftDetailResponse
import cc.miaooo.waves.goods.sourcing.dto.SourcingDraftSummaryResponse
import cc.miaooo.waves.goods.sourcing.dto.SourcingImportResponse
import cc.miaooo.waves.goods.sourcing.dto.SourcingJobItemResultDto
import cc.miaooo.waves.goods.sourcing.dto.SourcingJobResponse
import cc.miaooo.waves.goods.sourcing.dto.SourcingJobResultSummaryDto
import cc.miaooo.waves.goods.sourcing.dto.SourcingMediaAssetDto
import cc.miaooo.waves.goods.sourcing.dto.SourcingMediaRole
import cc.miaooo.waves.goods.sourcing.dto.SourcingMediaStatus
import cc.miaooo.waves.goods.sourcing.dto.SourcingMediaUploaderInfoDto
import cc.miaooo.waves.goods.sourcing.dto.SourcingProviderInfoDto
import cc.miaooo.waves.goods.sourcing.dto.SourcingProvidersResponse
import cc.miaooo.waves.goods.sourcing.dto.SourcingSkuDraftDto
import cc.miaooo.waves.goods.sourcing.dto.SpecMappingDto
import cc.miaooo.waves.goods.sourcing.dto.SupplierSummaryDto
import cc.miaooo.waves.goods.sourcing.dto.UpdateSourcingDraftRequest
import cc.miaooo.waves.goods.sourcing.dto.VariantOptionDto
import cc.miaooo.waves.goods.sourcing.entity.SourcingDraftStatus
import cc.miaooo.waves.goods.sourcing.entity.SourcingJobStatus
import cc.miaooo.waves.goods.sourcing.entity.SourcingTriggerMode
import cc.miaooo.waves.goods.sourcing.entity.SpecMappingMode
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
            SourcingTriggerMode::class.java,
            SourcingJobStatus::class.java,
            SourcingDraftStatus::class.java,
            SpecMappingMode::class.java,
            SourcingMediaRole::class.java,
            SourcingMediaStatus::class.java,
            SourcingMediaAssetDto::class.java,
            SourcingMediaUploaderInfoDto::class.java,
            PriceTierDto::class.java,
            SourcingAttributeDto::class.java,
            VariantOptionDto::class.java,
            SpecMappingDto::class.java,
            SourcingSkuDraftDto::class.java,
            SupplierSummaryDto::class.java,
            CreateSourcingJobRequest::class.java,
            SourcingProviderInfoDto::class.java,
            SourcingProvidersResponse::class.java,
            SourcingJobItemResultDto::class.java,
            SourcingJobResultSummaryDto::class.java,
            SourcingJobResponse::class.java,
            SourcingDraftSummaryResponse::class.java,
            SourcingDraftDetailResponse::class.java,
            UpdateSourcingDraftRequest::class.java,
            SourcingImportResponse::class.java,
            SourcingDraftImported::class.java,
            SourcingDraftImportedPayload::class.java,
            SourcingSupplierPayload::class.java,
            SourcingPriceTierPayload::class.java,
            SourcingImportedSkuPayload::class.java,
        )
    }
}
