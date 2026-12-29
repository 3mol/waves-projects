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
import cc.miaooo.waves.common.storage.LocalStorageProperties
import cc.miaooo.waves.common.storage.S3StorageProperties
import cc.miaooo.waves.common.storage.WavesStorageProperties
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.aot.hint.MemberCategory
import org.springframework.aot.hint.RuntimeHints
import org.springframework.aot.hint.predicate.RuntimeHintsPredicates

class BaseNativeConfigurationTest {

    @Test
    fun `provides all base permissions and registers reflection hints`() {
        val config = BaseNativeConfiguration()
        assertThat(config.basePermissionProvider().permissions())
            .containsExactlyElementsOf(BaseDomainPermission.entries)

        val hints = RuntimeHints()
        BaseRuntimeHints().registerHints(hints, javaClass.classLoader)

        assertThat(RuntimeHintsPredicates.reflection().onType(BaseDomainPermission::class.java)).accepts(hints)
        listOf(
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
        ).forEach { cls ->
            assertThat(RuntimeHintsPredicates.reflection().onType(cls)).accepts(hints)
        }
        assertThat(
            RuntimeHintsPredicates.reflection().onType(ShopService::class.java)
                .withMemberCategories(
                    MemberCategory.INVOKE_DECLARED_CONSTRUCTORS,
                    MemberCategory.INTROSPECT_DECLARED_CONSTRUCTORS,
                ),
        ).accepts(hints)
    }
}
