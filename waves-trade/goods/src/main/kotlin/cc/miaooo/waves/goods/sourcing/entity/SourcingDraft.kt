package cc.miaooo.waves.goods.sourcing.entity

import cc.miaooo.waves.common.entity.BaseEntity
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
import java.math.BigDecimal
import java.time.LocalDateTime

@Entity
@Table(
    name = "sourcing_draft",
    uniqueConstraints = [
        UniqueConstraint(name = "uk_sourcing_draft_code", columnNames = ["draft_code"]),
        UniqueConstraint(name = "uk_sourcing_draft_platform_offer", columnNames = ["source_platform", "source_offer_id"]),
    ],
)
class SourcingDraft : BaseEntity() {

    @Column(name = "draft_code", nullable = false, length = 64)
    var draftCode: String = ""

    @Column(name = "latest_job_code", length = 64)
    var latestJobCode: String? = null

    @Column(name = "media_collection_name", length = 255)
    var mediaCollectionName: String? = null

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "media_assets_json", nullable = false, columnDefinition = "jsonb")
    var mediaAssetsJson: String = "[]"

    @Column(name = "source_platform", nullable = false, length = 32)
    var sourcePlatform: String = "1688"

    @Column(name = "source_offer_id", nullable = false, length = 64)
    var sourceOfferId: String = ""

    @Column(name = "source_url", nullable = false, columnDefinition = "text")
    var sourceUrl: String = ""

    @Enumerated(EnumType.STRING)
    @Column(name = "draft_status", nullable = false, length = 32)
    var draftStatus: SourcingDraftStatus = SourcingDraftStatus.DRAFT

    @Column(name = "title", nullable = false, length = 512)
    var title: String = ""

    @Column(name = "title_translated", length = 512)
    var titleTranslated: String? = null

    @Column(name = "description", nullable = false, columnDefinition = "text")
    var description: String = ""

    @Column(name = "brand", nullable = false, length = 128)
    var brand: String = ""

    @Column(name = "target_category_code", nullable = false, length = 64)
    var targetCategoryCode: String = ""

    @Column(name = "target_spu_code", nullable = false, length = 128)
    var targetSpuCode: String = ""

    @Column(name = "thumbnail_url", columnDefinition = "text")
    var thumbnailUrl: String? = null

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "images_json", nullable = false, columnDefinition = "jsonb")
    var imagesJson: String = "[]"

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "detail_images_json", nullable = false, columnDefinition = "jsonb")
    var detailImagesJson: String = "[]"

    @Column(name = "currency", nullable = false, length = 16)
    var currency: String = "CNY"

    @Column(name = "price_type", length = 32)
    var priceType: String? = null

    @Column(name = "price_min", precision = 19, scale = 4)
    var priceMin: BigDecimal? = null

    @Column(name = "price_max", precision = 19, scale = 4)
    var priceMax: BigDecimal? = null

    @Column(name = "min_order_quantity")
    var minOrderQuantity: Int? = null

    @Column(name = "unit_weight_kg", precision = 12, scale = 4)
    var unitWeightKg: BigDecimal? = null

    @Column(name = "shipping_fee_cny", precision = 19, scale = 4)
    var shippingFeeCny: BigDecimal? = null

    @Column(name = "dropshipping_supported")
    var dropshippingSupported: Boolean? = null

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "price_tiers_json", nullable = false, columnDefinition = "jsonb")
    var priceTiersJson: String = "[]"

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "supplier_json", nullable = false, columnDefinition = "jsonb")
    var supplierJson: String = "{}"

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "attributes_json", nullable = false, columnDefinition = "jsonb")
    var attributesJson: String = "[]"

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "variant_options_json", nullable = false, columnDefinition = "jsonb")
    var variantOptionsJson: String = "[]"

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "spec_mappings_json", nullable = false, columnDefinition = "jsonb")
    var specMappingsJson: String = "[]"

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "sku_drafts_json", nullable = false, columnDefinition = "jsonb")
    var skuDraftsJson: String = "[]"

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "raw_payload_json", nullable = false, columnDefinition = "jsonb")
    var rawPayloadJson: String = "{}"

    @Column(name = "imported_spu_code", length = 128)
    var importedSpuCode: String? = null

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "imported_sku_codes_json", nullable = false, columnDefinition = "jsonb")
    var importedSkuCodesJson: String = "[]"

    @Column(name = "imported_at")
    var importedAt: LocalDateTime? = null
}
