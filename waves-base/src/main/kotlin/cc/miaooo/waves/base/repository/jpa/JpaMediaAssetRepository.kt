package cc.miaooo.waves.base.repository.jpa

import cc.miaooo.waves.base.entity.AssetBizScope
import cc.miaooo.waves.base.entity.AssetStatus
import cc.miaooo.waves.base.entity.AssetType
import cc.miaooo.waves.base.entity.AssetVisibility
import cc.miaooo.waves.base.entity.MediaAsset
import cc.miaooo.waves.base.repository.MediaAssetRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository

interface JpaMediaAssetRepositoryInner : JpaRepository<MediaAsset, Long> {
    fun findByAssetCode(assetCode: String): MediaAsset?

    @Query(
        """
        SELECT a FROM MediaAsset a
        WHERE a.status = :status
          AND a.deletedAt IS NULL
          AND (:assetType IS NULL OR a.assetType = :assetType)
          AND (:bizScope IS NULL OR a.bizScope = :bizScope)
          AND (:visibility IS NULL OR a.visibility = :visibility)
          AND (
            :keyword IS NULL
            OR LOWER(a.originalName) LIKE LOWER(CONCAT('%', :keyword, '%'))
            OR LOWER(a.assetCode) LIKE LOWER(CONCAT('%', :keyword, '%'))
            OR LOWER(a.tags) LIKE LOWER(CONCAT('%', :keyword, '%'))
          )
        ORDER BY a.createdAt DESC, a.id DESC
        """,
    )
    fun search(
        @Param("status") status: AssetStatus,
        @Param("assetType") assetType: AssetType?,
        @Param("bizScope") bizScope: AssetBizScope?,
        @Param("visibility") visibility: AssetVisibility?,
        @Param("keyword") keyword: String?,
        pageable: Pageable,
    ): Page<MediaAsset>
}

@Repository
@Profile("db")
class JpaMediaAssetRepositoryAdapter(
    private val inner: JpaMediaAssetRepositoryInner,
) : MediaAssetRepository {

    override fun save(entity: MediaAsset): MediaAsset = inner.save(entity)
    override fun findById(id: Long): MediaAsset? = inner.findById(id).orElse(null)
    override fun findAll(): List<MediaAsset> = inner.findAll()
    override fun findAll(pageable: Pageable): Page<MediaAsset> = inner.findAll(pageable)
    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }

    override fun findByAssetCode(assetCode: String): MediaAsset? = inner.findByAssetCode(assetCode)

    override fun search(
        assetType: AssetType?,
        bizScope: AssetBizScope?,
        visibility: AssetVisibility?,
        keyword: String?,
        pageable: Pageable,
    ): Page<MediaAsset> = inner.search(
        status = AssetStatus.ACTIVE,
        assetType = assetType,
        bizScope = bizScope,
        visibility = visibility,
        keyword = keyword?.trim()?.takeIf { it.isNotEmpty() },
        pageable = pageable,
    )
}
