package cc.miaooo.waves.goods.publish.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.enum.SpuPublishStatus
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
import java.time.LocalDateTime

@Entity
@Table(
    name = "spu_channel_listing",
    uniqueConstraints = [
        UniqueConstraint(name = "uk_spu_channel_listing_spu_shop", columnNames = ["spu_code", "shop_code"]),
    ],
)
class SpuChannelListing : BaseEntity() {

    @Column(name = "spu_code", nullable = false, length = 128)
    var spuCode: String = ""

    @Column(name = "shop_code", nullable = false, length = 64)
    var shopCode: String = ""

    @Enumerated(EnumType.STRING)
    @Column(name = "sales_platform", nullable = false, length = 32)
    var salesPlatform: SalesPlatform = SalesPlatform.INDEPENDENT

    @Enumerated(EnumType.STRING)
    @Column(name = "publish_status", nullable = false, length = 32)
    var publishStatus: SpuPublishStatus = SpuPublishStatus.DRAFT

    @Column(name = "target_status", nullable = false, length = 32)
    var targetStatus: String = "published"

    @Column(name = "title", nullable = false, length = 255)
    var title: String = ""

    @Column(name = "subtitle", length = 255)
    var subtitle: String? = null

    @Column(name = "handle", nullable = false, length = 255)
    var handle: String = ""

    @Column(name = "description", nullable = false, columnDefinition = "text")
    var description: String = ""

    @Column(name = "thumbnail_url", columnDefinition = "text")
    var thumbnailUrl: String? = null

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "images_json", nullable = false, columnDefinition = "jsonb")
    var imagesJson: String = "[]"

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "options_json", nullable = false, columnDefinition = "jsonb")
    var optionsJson: String = "[]"

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "channel_config_json", nullable = false, columnDefinition = "jsonb")
    var channelConfigJson: String = "{}"

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "variants_json", nullable = false, columnDefinition = "jsonb")
    var variantsJson: String = "[]"

    @Column(name = "external_product_id", length = 128)
    var externalProductId: String? = null

    @Column(name = "last_publish_request_id", length = 128)
    var lastPublishRequestId: String? = null

    @Column(name = "last_error_code", length = 64)
    var lastErrorCode: String? = null

    @Column(name = "last_error_message", columnDefinition = "text")
    var lastErrorMessage: String? = null

    @Column(name = "last_published_at")
    var lastPublishedAt: LocalDateTime? = null
}
