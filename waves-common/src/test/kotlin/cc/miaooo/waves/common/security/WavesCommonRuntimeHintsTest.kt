package cc.miaooo.waves.common.security

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.event.DomainEvent
import cc.miaooo.waves.common.enum.PublishAction
import cc.miaooo.waves.common.enum.SalesOrderAbnormalReason
import cc.miaooo.waves.common.enum.SpuPublishStatus
import cc.miaooo.waves.common.event.GoodsPublishCompleted
import cc.miaooo.waves.common.event.GoodsPublishCompletedPayload
import cc.miaooo.waves.common.event.GoodsPublishRequested
import cc.miaooo.waves.common.event.GoodsPublishRequestedPayload
import cc.miaooo.waves.common.event.HandedOverItemPayload
import cc.miaooo.waves.common.event.PlatformOrderReceived
import cc.miaooo.waves.common.event.PlatformProductSynced
import cc.miaooo.waves.common.event.PublishChannelConfigPayload
import cc.miaooo.waves.common.event.PublishOptionPayload
import cc.miaooo.waves.common.event.PublishPricePayload
import cc.miaooo.waves.common.event.PublishStepLog
import cc.miaooo.waves.common.event.PublishVariantPayload
import cc.miaooo.waves.common.event.PublishVariantResultPayload
import cc.miaooo.waves.common.event.SalesOrderCancelled
import cc.miaooo.waves.common.event.SalesOrderCancelledPayload
import cc.miaooo.waves.common.event.SalesOrderSkuMissing
import cc.miaooo.waves.common.event.SalesPackageHandedOver
import cc.miaooo.waves.common.event.SalesPackageHandedOverPayload
import cc.miaooo.waves.common.event.PurchaseCostAdjusted
import cc.miaooo.waves.common.event.ShopSecretConfigChanged
import cc.miaooo.waves.common.event.ShopSecretConfigChangedPayload
import cc.miaooo.waves.common.event.TransferOrderConfirmed
import cc.miaooo.waves.common.secret.AmazonPlatformSecret
import cc.miaooo.waves.common.secret.EbayPlatformSecret
import cc.miaooo.waves.common.secret.MedusaPlatformSecret
import cc.miaooo.waves.common.secret.PlatformSecret
import cc.miaooo.waves.common.secret.ShopSecretConfig
import cc.miaooo.waves.common.secret.ShopSecretSnapshot
import cc.miaooo.waves.common.secret.ShopifyPlatformSecret
import cc.miaooo.waves.common.secret.WalmartPlatformSecret
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.aot.hint.MemberCategory
import org.springframework.aot.hint.RuntimeHints
import org.springframework.aot.hint.TypeReference
import org.springframework.aot.hint.predicate.RuntimeHintsPredicates
import java.lang.reflect.Executable
import java.lang.reflect.Parameter
import java.sql.Types

class WavesCommonRuntimeHintsTest {

    @Test
    fun `registers common reflection hints for native image`() {
        val hints = RuntimeHints()
        WavesCommonRuntimeHints().registerHints(hints, javaClass.classLoader)

        listOf(
            AuthPrincipal::class.java,
            PrincipalType::class.java,
            PermissionMetadata::class.java,
            ResponseDto::class.java,
            PageResponse::class.java,
            DomainEvent::class.java,
            PlatformOrderReceived::class.java,
            PlatformProductSynced::class.java,
            GoodsPublishRequested::class.java,
            GoodsPublishRequestedPayload::class.java,
            GoodsPublishCompleted::class.java,
            GoodsPublishCompletedPayload::class.java,
            PublishAction::class.java,
            SpuPublishStatus::class.java,
            PublishOptionPayload::class.java,
            PublishPricePayload::class.java,
            PublishChannelConfigPayload::class.java,
            PublishVariantPayload::class.java,
            PublishVariantResultPayload::class.java,
            PublishStepLog::class.java,
            SalesOrderCancelled::class.java,
            SalesOrderCancelledPayload::class.java,
            SalesOrderSkuMissing::class.java,
            SalesPackageHandedOver::class.java,
            SalesPackageHandedOverPayload::class.java,
            HandedOverItemPayload::class.java,
            SalesOrderAbnormalReason::class.java,
            TransferOrderConfirmed::class.java,
            PurchaseCostAdjusted::class.java,
            ShopSecretConfig::class.java,
            PlatformSecret::class.java,
            MedusaPlatformSecret::class.java,
            AmazonPlatformSecret::class.java,
            ShopifyPlatformSecret::class.java,
            EbayPlatformSecret::class.java,
            WalmartPlatformSecret::class.java,
            ShopSecretSnapshot::class.java,
            ShopSecretConfigChanged::class.java,
            ShopSecretConfigChangedPayload::class.java,
        ).forEach { cls ->
            assertThat(RuntimeHintsPredicates.reflection().onType(cls)).accepts(hints)
        }

        listOf(
            WavesAuthProperties::class.java,
            PermissionReportProperties::class.java,
            ShopSecretConfig::class.java,
            PlatformSecret::class.java,
            MedusaPlatformSecret::class.java,
            AmazonPlatformSecret::class.java,
            ShopifyPlatformSecret::class.java,
            EbayPlatformSecret::class.java,
            WalmartPlatformSecret::class.java,
            ShopSecretSnapshot::class.java,
            ShopSecretConfigChanged::class.java,
            ShopSecretConfigChangedPayload::class.java,
        ).forEach { cls ->
            assertThat(
                RuntimeHintsPredicates.reflection().onType(cls)
                    .withMemberCategories(
                        MemberCategory.INVOKE_DECLARED_CONSTRUCTORS,
                        MemberCategory.INVOKE_DECLARED_METHODS,
                        MemberCategory.DECLARED_FIELDS,
                    ),
            ).accepts(hints)
        }

        listOf(
            "kotlin.collections.EmptyList",
            "kotlin.collections.EmptySet",
            "kotlin.collections.EmptyMap",
        ).forEach { typeName ->
            assertThat(
                RuntimeHintsPredicates.reflection().onType(TypeReference.of(typeName))
                    .withMemberCategories(
                        MemberCategory.DECLARED_FIELDS,
                        MemberCategory.INVOKE_DECLARED_CONSTRUCTORS,
                        MemberCategory.INVOKE_DECLARED_METHODS,
                    ),
            ).accepts(hints)
        }

        listOf(
            "org.apache.coyote.AbstractProtocol",
            "org.apache.coyote.http11.AbstractHttp11Protocol",
            "org.apache.coyote.http11.AbstractHttp11JsseProtocol",
            "org.apache.coyote.http11.Http11NioProtocol",
        ).forEach { typeName ->
            assertThat(
                RuntimeHintsPredicates.reflection().onType(TypeReference.of(typeName))
                    .withMemberCategory(MemberCategory.INVOKE_PUBLIC_METHODS),
            ).accepts(hints)
        }

        listOf(Executable::class.java, Parameter::class.java).forEach { cls ->
            assertThat(
                RuntimeHintsPredicates.reflection().onType(cls)
                    .withMemberCategory(MemberCategory.INVOKE_PUBLIC_METHODS),
            ).accepts(hints)
        }

        assertThat(
            RuntimeHintsPredicates.reflection().onType(TypeReference.of("com.zaxxer.hikari.HikariDataSource"))
                .withMemberCategory(MemberCategory.DECLARED_FIELDS),
        ).accepts(hints)

        assertThat(
            RuntimeHintsPredicates.reflection().onType(Types::class.java)
                .withMemberCategory(MemberCategory.DECLARED_FIELDS),
        ).accepts(hints)

        listOf(
            "feign.Capability",
            "feign.micrometer.MicrometerObservationCapability",
            "feign.micrometer.MicrometerCapability",
        ).forEach { typeName ->
            assertThat(
                RuntimeHintsPredicates.reflection().onType(TypeReference.of(typeName))
                    .withMemberCategory(MemberCategory.INVOKE_PUBLIC_METHODS),
            ).accepts(hints)
        }
    }
}
