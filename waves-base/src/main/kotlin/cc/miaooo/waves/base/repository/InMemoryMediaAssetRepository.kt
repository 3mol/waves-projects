package cc.miaooo.waves.base.repository

import cc.miaooo.waves.base.entity.AssetBizScope
import cc.miaooo.waves.base.entity.AssetStatus
import cc.miaooo.waves.base.entity.AssetType
import cc.miaooo.waves.base.entity.AssetVisibility
import cc.miaooo.waves.base.entity.MediaAsset
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.common.repository.InMemoryRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemoryMediaAssetRepository : InMemoryRepository<MediaAsset>(), MediaAssetRepository {

    private val writeLock = Any()

    override fun save(entity: MediaAsset): MediaAsset = synchronized(writeLock) {
        val codeConflict = store.values.any { it.id != entity.id && it.assetCode == entity.assetCode }
        if (codeConflict) {
            throw BusinessException(BusinessException.ASSET_UPLOAD_INVALID, "素材编码已存在: ${entity.assetCode}")
        }
        val objectConflict = store.values.any {
            it.id != entity.id && it.bucket == entity.bucket && it.objectKey == entity.objectKey
        }
        if (objectConflict) {
            throw BusinessException(BusinessException.ASSET_UPLOAD_INVALID, "对象键已存在: ${entity.bucket}/${entity.objectKey}")
        }
        super.save(entity)
    }

    override fun findByAssetCode(assetCode: String): MediaAsset? =
        store.values.firstOrNull { it.assetCode == assetCode }

    override fun search(
        assetType: AssetType?,
        bizScope: AssetBizScope?,
        visibility: AssetVisibility?,
        keyword: String?,
        pageable: Pageable,
    ): Page<MediaAsset> {
        val kw = keyword?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        val matched = store.values
            .filter { it.status == AssetStatus.ACTIVE && it.deletedAt == null }
            .filter { assetType == null || it.assetType == assetType }
            .filter { bizScope == null || it.bizScope == bizScope }
            .filter { visibility == null || it.visibility == visibility }
            .filter {
                kw == null ||
                    it.originalName.lowercase().contains(kw) ||
                    it.assetCode.lowercase().contains(kw) ||
                    it.tags.lowercase().contains(kw)
            }
            .sortedWith(compareByDescending<MediaAsset> { it.createdAt }.thenByDescending { it.id })

        val from = pageable.offset.toInt().coerceAtMost(matched.size)
        val to = (from + pageable.pageSize).coerceAtMost(matched.size)
        val content = if (from >= to) emptyList() else matched.subList(from, to)
        return PageImpl(content, pageable, matched.size.toLong())
    }
}
