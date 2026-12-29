package cc.miaooo.waves.base.repository.jpa

import cc.miaooo.waves.base.entity.AssetBizScope
import cc.miaooo.waves.base.entity.AssetStatus
import cc.miaooo.waves.base.entity.AssetType
import cc.miaooo.waves.base.entity.AssetVisibility
import cc.miaooo.waves.base.entity.MediaAsset
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest
import org.springframework.data.domain.PageRequest
import java.time.LocalDateTime

@DataJpaTest(
    properties = [
        "spring.profiles.active=jpa-test",
        "spring.datasource.url=jdbc:h2:mem:media-asset;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.flyway.enabled=false",
    ],
)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class JpaMediaAssetRepositoryAdapterTest {

    @Autowired
    private lateinit var inner: JpaMediaAssetRepositoryInner

    @Test
    fun `persists searches and excludes soft-deleted assets`() {
        val adapter = JpaMediaAssetRepositoryAdapter(inner)

        val img = MediaAsset().apply {
            assetCode = "AST-20261229-0001"
            originalName = "shoe-main.png"
            assetType = AssetType.IMAGE
            bizScope = AssetBizScope.GOODS
            visibility = AssetVisibility.PUBLIC
            status = AssetStatus.ACTIVE
            storageProvider = "s3"
            bucket = "waves-public"
            objectKey = "public/goods/2026/12/a.png"
            contentType = "image/png"
            sizeBytes = 1024L
            tags = "主图,鞋类"
        }
        val deleted = MediaAsset().apply {
            assetCode = "AST-20261229-0002"
            originalName = "old-shoe.png"
            assetType = AssetType.IMAGE
            bizScope = AssetBizScope.GOODS
            visibility = AssetVisibility.PUBLIC
            status = AssetStatus.ACTIVE
            storageProvider = "s3"
            bucket = "waves-public"
            objectKey = "public/goods/2026/12/b.png"
            contentType = "image/png"
            sizeBytes = 512L
            deletedAt = LocalDateTime.now()
        }

        adapter.save(img)
        adapter.save(deleted)

        assertThat(adapter.findByAssetCode("AST-20261229-0001")).isNotNull
        val page = adapter.search(AssetType.IMAGE, AssetBizScope.GOODS, AssetVisibility.PUBLIC, "鞋类", PageRequest.of(0, 10))
        assertThat(page.totalElements).isEqualTo(1L)
        assertThat(page.content[0].assetCode).isEqualTo("AST-20261229-0001")
    }
}
