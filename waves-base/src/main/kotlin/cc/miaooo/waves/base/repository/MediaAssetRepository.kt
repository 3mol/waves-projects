package cc.miaooo.waves.base.repository

import cc.miaooo.waves.base.entity.AssetBizScope
import cc.miaooo.waves.base.entity.AssetType
import cc.miaooo.waves.base.entity.AssetVisibility
import cc.miaooo.waves.base.entity.MediaAsset
import cc.miaooo.waves.common.repository.Repository
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable

interface MediaAssetRepository : Repository<MediaAsset, Long> {
    fun findByAssetCode(assetCode: String): MediaAsset?

    fun search(
        assetType: AssetType?,
        bizScope: AssetBizScope?,
        visibility: AssetVisibility?,
        keyword: String?,
        pageable: Pageable,
    ): Page<MediaAsset>
}
