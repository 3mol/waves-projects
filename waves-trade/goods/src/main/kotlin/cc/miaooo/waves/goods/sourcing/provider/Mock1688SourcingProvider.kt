package cc.miaooo.waves.goods.sourcing.provider

import cc.miaooo.waves.goods.sourcing.service.OfferUrlParser
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.springframework.stereotype.Component
import java.math.BigDecimal
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * 零额度 Mock 1688 采集通道：返回贴合 `scrapewise/alibaba-1688-scraper` 结构的确定性样本，
 * 便于本地开发、自动化测试与演示。
 */
@Component
class Mock1688SourcingProvider : SourcingProvider {

    private val objectMapper: ObjectMapper = jacksonObjectMapper()
    private val datasets = ConcurrentHashMap<String, List<JsonNode>>()

    override val providerCode: String = CODE

    override fun isAvailable(): Boolean = true

    override fun unavailableReason(): String? = null

    override fun submitOfferUrlsJob(
        offerUrls: List<String>,
        translateTo: String?,
        maxChargeUsd: BigDecimal,
    ): SubmittedRun {
        val runId = "mock-run-${UUID.randomUUID().toString().replace("-", "").take(10)}"
        val datasetId = "mock-ds-${UUID.randomUUID().toString().replace("-", "").take(10)}"
        val withTranslation = !translateTo.isNullOrBlank()
        val items = offerUrls.mapIndexed { idx, url ->
            val offerId = OfferUrlParser.extractOfferId(url) ?: "9900000000${idx + 1}"
            buildMockItem(offerId, url, idx, withTranslation)
        }
        datasets[datasetId] = items
        return SubmittedRun(
            externalRunId = runId,
            externalDatasetId = datasetId,
            initialStatus = "SUCCEEDED",
            immediateTerminal = true,
        )
    }

    override fun pollJobStatus(externalRunId: String): RunStatusResult =
        RunStatusResult(
            status = "SUCCEEDED",
            externalDatasetId = null,
            usageTotalUsd = BigDecimal.ZERO,
        )

    override fun fetchDatasetItems(externalDatasetId: String): List<JsonNode> =
        datasets.remove(externalDatasetId) ?: emptyList()

    private fun buildMockItem(offerId: String, url: String, index: Int, translate: Boolean): JsonNode {
        val isTiered = index % 2 == 1
        val item = linkedMapOf<String, Any?>(
            "type" to "product",
            "offerId" to offerId,
            "url" to url,
            "title" to if (isTiered) "双层针刺瑜伽按摩垫 出口跨境款 $offerId" else "硅胶防摔磁吸手机壳 适用多型号 $offerId",
            "currency" to "CNY",
            "unit" to "个",
            "price" to if (isTiered) 17.08 else 8.50,
            "priceType" to if (isTiered) "quantity_tiers" else "per_variant",
            "priceMin" to if (isTiered) 15.00 else 8.50,
            "priceMax" to if (isTiered) 17.08 else 11.20,
            "minOrderQuantity" to 1,
            "stockAvailable" to 1800,
            "soldOut" to false,
            "dropshippingSupported" to true,
            "unitWeightKg" to if (isTiered) 0.34 else 0.05,
            "shippingFeeCny" to 6.0,
            "shipsFrom" to "浙江金华",
            "province" to "浙江",
            "city" to "金华市",
            "deliveryDays" to 2,
            "imageUrl" to "mock://1688/$offerId/main-1.jpg",
            "images" to listOf(
                "mock://1688/$offerId/main-1.jpg",
                "mock://1688/$offerId/main-2.jpg",
            ),
            "descriptionText" to "源头工厂直供，支持一件代发与跨境打包。",
            "descriptionImages" to listOf(
                "mock://1688/$offerId/detail-1.jpg",
            ),
            "priceTiers" to if (isTiered) {
                listOf(
                    mapOf("minQuantity" to 1, "maxQuantity" to 1, "price" to 17.08),
                    mapOf("minQuantity" to 2, "maxQuantity" to null, "price" to 15.00),
                )
            } else {
                emptyList<Any>()
            },
            "attributes" to listOf(
                mapOf("name" to "材质", "value" to if (isTiered) "PP+海绵" else "液态硅胶"),
                mapOf("name" to "品牌", "value" to "WavesDemo"),
            ),
            "variantOptions" to listOf(
                mapOf("name" to "颜色", "values" to listOf("紫色", "黑色")),
                mapOf("name" to "尺码", "values" to listOf("标准款", "加大款")),
            ),
            "skuDetails" to listOf(
                mapOf(
                    "skuId" to "${offerId}-1",
                    "specId" to "spec-1",
                    "name" to "紫色 / 标准款",
                    "options" to mapOf("颜色" to "紫色", "尺码" to "标准款"),
                    "price" to if (isTiered) null else 8.50,
                    "discountPrice" to null,
                    "stock" to 500,
                    "imageUrl" to "mock://1688/$offerId/sku-purple.jpg",
                ),
                mapOf(
                    "skuId" to "${offerId}-2",
                    "specId" to "spec-2",
                    "name" to "黑色 / 加大款",
                    "options" to listOf(
                        mapOf("name" to "颜色", "value" to "黑色"),
                        mapOf("axis" to "尺码", "value" to "加大款"),
                    ),
                    "price" to if (isTiered) null else 11.20,
                    "discountPrice" to if (isTiered) null else 9.90,
                    "stock" to 0,
                    "imageUrl" to "mock://1688/$offerId/sku-black.jpg",
                ),
            ),
            "supplier" to mapOf(
                "companyName" to "杭州示例严选供应链有限公司",
                "memberId" to "b2b-mock-$offerId",
                "shopUrl" to "https://shop$offerId.1688.com",
                "businessType" to "生产加工",
                "isFactory" to true,
                "badge" to "verified_merchant",
                "trustPassYears" to 6,
                "isTrustPassMember" to true,
                "province" to "浙江",
                "city" to "金华市",
                "repurchaseRatePercent" to 33.0,
                "scores" to mapOf("overall" to 4.8),
            ),
            "detailsLoaded" to true,
            "errorCode" to null,
        )
        if (translate) {
            item["titleTranslated"] = if (isTiered) {
                "Acupressure Yoga Massage Mat Cross-Border $offerId"
            } else {
                "Magnetic Silicone Phone Case $offerId"
            }
            item["translatedTo"] = "en"
        }
        return objectMapper.valueToTree(item)
    }

    companion object {
        const val CODE = "MOCK_1688"
    }
}
