package cc.miaooo.waves.base.repository.jpa

import cc.miaooo.waves.base.entity.AssetBizScope
import cc.miaooo.waves.base.entity.AssetStatus
import cc.miaooo.waves.base.entity.AssetType
import cc.miaooo.waves.base.entity.AssetVisibility
import cc.miaooo.waves.base.entity.MediaAsset
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest
import org.springframework.data.domain.PageImpl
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

    @Test
    fun `searches with blank or null filters and excludes inactive or deleted assets`() {
        val adapter = JpaMediaAssetRepositoryAdapter(inner)

        val img = asset(
            code = "AST-20261229-0001",
            name = "shoe-main.png",
            type = AssetType.IMAGE,
            scope = AssetBizScope.GOODS,
            visibility = AssetVisibility.PUBLIC,
            objectKey = "public/goods/2026/12/a.png",
            tags = "主图,鞋类",
        )
        val doc = asset(
            code = "AST-20261229-0002",
            name = "manual.pdf",
            type = AssetType.FILE,
            scope = AssetBizScope.GENERAL,
            visibility = AssetVisibility.PRIVATE,
            objectKey = "private/general/2026/12/manual.pdf",
            tags = "文档",
        )
        val softDeleted = asset(
            code = "AST-20261229-0003",
            name = "old-shoe.png",
            type = AssetType.IMAGE,
            scope = AssetBizScope.GOODS,
            visibility = AssetVisibility.PUBLIC,
            objectKey = "public/goods/2026/12/b.png",
            deletedAt = LocalDateTime.now(),
        )
        val pending = asset(
            code = "AST-20261229-0004",
            name = "pending-shoe.png",
            type = AssetType.IMAGE,
            scope = AssetBizScope.GOODS,
            visibility = AssetVisibility.PUBLIC,
            status = AssetStatus.PENDING,
            objectKey = "public/goods/2026/12/c.png",
        )
        val deletedStatus = asset(
            code = "AST-20261229-0005",
            name = "deleted-shoe.png",
            type = AssetType.IMAGE,
            scope = AssetBizScope.GOODS,
            visibility = AssetVisibility.PUBLIC,
            status = AssetStatus.DELETED,
            objectKey = "public/goods/2026/12/d.png",
        )

        listOf(img, doc, softDeleted, pending, deletedStatus).forEach { adapter.save(it) }
        val pageable = PageRequest.of(0, 10)

        for (blankKeyword in listOf(null, "", "   ")) {
            val page = adapter.search(null, null, null, blankKeyword, pageable)
            assertThat(page.totalElements).isEqualTo(2L)
            assertThat(page.content.map { it.assetCode })
                .containsExactlyInAnyOrder("AST-20261229-0001", "AST-20261229-0002")
        }

        assertThat(adapter.search(null, null, null, "  SHOE  ", pageable).content.map { it.assetCode })
            .containsExactly("AST-20261229-0001")
        assertThat(adapter.search(null, null, null, "0001", pageable).content.map { it.assetCode })
            .containsExactly("AST-20261229-0001")
        assertThat(adapter.search(null, null, null, "鞋类", pageable).content.map { it.assetCode })
            .containsExactly("AST-20261229-0001")

        assertThat(adapter.search(AssetType.FILE, null, null, null, pageable).content.map { it.assetCode })
            .containsExactly("AST-20261229-0002")
        assertThat(adapter.search(null, AssetBizScope.GENERAL, null, null, pageable).content.map { it.assetCode })
            .containsExactly("AST-20261229-0002")
        assertThat(adapter.search(null, null, AssetVisibility.PRIVATE, null, pageable).content.map { it.assetCode })
            .containsExactly("AST-20261229-0002")
        assertThat(adapter.search(AssetType.IMAGE, AssetBizScope.GENERAL, null, null, pageable).totalElements)
            .isZero()
    }

    @Test
    fun `normalizes null and blank keywords to empty string before delegating`() {
        val mockInner = mock(JpaMediaAssetRepositoryInner::class.java)
        val adapter = JpaMediaAssetRepositoryAdapter(mockInner)
        val pageable = PageRequest.of(0, 10)
        val emptyPage = PageImpl<MediaAsset>(emptyList(), pageable, 0L)

        `when`(mockInner.search(AssetStatus.ACTIVE, null, null, null, "", pageable)).thenReturn(emptyPage)
        `when`(mockInner.search(AssetStatus.ACTIVE, null, null, null, "Shoe", pageable)).thenReturn(emptyPage)

        adapter.search(null, null, null, null, pageable)
        adapter.search(null, null, null, "", pageable)
        adapter.search(null, null, null, "   ", pageable)
        adapter.search(null, null, null, "  Shoe  ", pageable)

        verify(mockInner, org.mockito.Mockito.times(3))
            .search(AssetStatus.ACTIVE, null, null, null, "", pageable)
        verify(mockInner)
            .search(AssetStatus.ACTIVE, null, null, null, "Shoe", pageable)
    }

    private fun asset(
        code: String,
        name: String,
        type: AssetType,
        scope: AssetBizScope,
        visibility: AssetVisibility,
        objectKey: String,
        status: AssetStatus = AssetStatus.ACTIVE,
        tags: String = "",
        deletedAt: LocalDateTime? = null,
    ): MediaAsset = MediaAsset().apply {
        this.assetCode = code
        this.originalName = name
        this.assetType = type
        this.bizScope = scope
        this.visibility = visibility
        this.status = status
        this.storageProvider = "s3"
        this.bucket = if (visibility == AssetVisibility.PUBLIC) "waves-public" else "waves-private"
        this.objectKey = objectKey
        this.contentType = if (type == AssetType.IMAGE) "image/png" else "application/pdf"
        this.sizeBytes = 1024L
        this.tags = tags
        this.deletedAt = deletedAt
    }
}
