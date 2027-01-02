package cc.miaooo.waves.goods.sourcing

import cc.miaooo.waves.goods.sourcing.service.Apify1688Normalizer
import cc.miaooo.waves.goods.sourcing.service.Normalized1688Row
import cc.miaooo.waves.goods.sourcing.service.OfferUrlParser
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.math.BigDecimal

class OfferUrlParserAndNormalizerTest {

    private val mapper = jacksonObjectMapper()

    @Test
    fun `offer url parser extracts deduplicates canonicalizes and records invalid tokens`() {
        val parsed = OfferUrlParser.parse(
            listOf(
                "https://detail.1688.com/offer/1057376718563.html?spm=a2615.1",
                "1057376718563, https://m.1688.com/offer/992694946005.html\nbad-link",
            ),
        )
        assertThat(parsed.entries.map { it.offerId }).containsExactly("1057376718563", "992694946005")
        assertThat(parsed.entries[0].canonicalUrl).isEqualTo("https://detail.1688.com/offer/1057376718563.html")
        assertThat(parsed.invalidInputs).containsExactly("bad-link")
    }

    @Test
    fun `normalizer handles quantity_tiers null sku price, object and array options formats`() {
        val json = """
            {
              "type": "product",
              "offerId": "1057376718563",
              "url": "https://detail.1688.com/offer/1057376718563.html",
              "title": "双层针刺瑜伽垫",
              "titleTranslated": "Acupressure Yoga Mat",
              "price": 17.08,
              "priceType": "quantity_tiers",
              "priceMin": 15.0,
              "priceMax": 17.08,
              "priceTiers": [
                {"minQuantity": 1, "maxQuantity": 1, "price": 17.08},
                {"minQuantity": 2, "maxQuantity": null, "price": 15.0}
              ],
              "imageUrl": "https://cbu01.alicdn.com/main1.jpg",
              "images": ["https://cbu01.alicdn.com/main1.jpg", "https://cbu01.alicdn.com/main2.jpg"],
              "descriptionImages": ["https://cbu01.alicdn.com/detail1.jpg"],
              "attributes": [{"name": "品牌", "value": "WavesFit"}, {"name": "材质", "value": "PP"}],
              "variantOptions": [
                {"name": "颜色", "values": ["紫色", "黑色"], "nameTranslated": "Color"},
                {"name": "尺码", "values": ["S", "L"]}
              ],
              "skuDetails": [
                {
                  "skuId": "sku-1",
                  "name": "紫色 / S",
                  "options": {"颜色": "紫色", "尺码": "S"},
                  "price": null,
                  "stock": 20,
                  "imageUrl": "https://cbu01.alicdn.com/purple.jpg"
                },
                {
                  "skuId": "sku-2",
                  "options": [{"name": "颜色", "value": "黑色"}, {"axis": "尺码", "value": "L"}],
                  "price": null,
                  "discountPrice": 14.5,
                  "stock": 0,
                  "imageUrl": "https://cbu01.alicdn.com/black.jpg"
                }
              ],
              "supplier": {"companyName": "杭州工厂", "badge": "super_factory", "scores": {"overall": 4.9}}
            }
        """.trimIndent()

        val row = Apify1688Normalizer.normalize(mapper.readTree(json)) as Normalized1688Row.ProductRow
        assertThat(row.brand).isEqualTo("WavesFit")
        assertThat(row.mainImageUrls).containsExactly("https://cbu01.alicdn.com/main1.jpg", "https://cbu01.alicdn.com/main2.jpg")
        assertThat(row.skuDrafts).hasSize(2)
        // quantity_tiers null price falls back to priceTiers[0].price (17.08)
        assertThat(row.skuDrafts[0].costPriceCny).isEqualByComparingTo(BigDecimal("17.08"))
        assertThat(row.skuDrafts[0].specs).containsEntry("颜色", "紫色").containsEntry("尺码", "S")
        assertThat(row.skuDrafts[0].selected).isTrue()
        // discountPrice wins and array options format parses cleanly; stock 0 unchecked by default
        assertThat(row.skuDrafts[1].costPriceCny).isEqualByComparingTo(BigDecimal("14.5"))
        assertThat(row.skuDrafts[1].specs).containsEntry("颜色", "黑色").containsEntry("尺码", "L")
        assertThat(row.skuDrafts[1].selected).isFalse()
        assertThat(row.skuDrafts[1].name).isEqualTo("黑色 / L")
        assertThat(row.specMappings.map { it.sourceAxisName }).containsExactly("颜色", "尺码")
        assertThat(row.supplier.scores["overall"]).isEqualByComparingTo(BigDecimal("4.9"))
    }

    @Test
    fun `normalizer falls back to variants, single default sku, and handles error rows`() {
        val variantsJson = """
            {
              "offerId": "111222333",
              "title": "Variants Only",
              "price": 9.9,
              "variants": [{"name": "红色", "imageUrl": "https://img/red.jpg"}]
            }
        """.trimIndent()
        val varRow = Apify1688Normalizer.normalize(mapper.readTree(variantsJson)) as Normalized1688Row.ProductRow
        assertThat(varRow.skuDrafts).hasSize(1)
        assertThat(varRow.skuDrafts[0].specs).containsEntry("规格", "红色")
        assertThat(varRow.skuDrafts[0].costPriceCny).isEqualByComparingTo(BigDecimal("9.9"))

        val singleJson = """{"offerId": "444555666", "title": "Single Item", "price": 5.0, "stockAvailable": 12}"""
        val singleRow = Apify1688Normalizer.normalize(mapper.readTree(singleJson)) as Normalized1688Row.ProductRow
        assertThat(singleRow.skuDrafts).hasSize(1)
        assertThat(singleRow.skuDrafts[0].specs).containsEntry("Default", "Default")

        val errJson = """{"type": "error", "offerId": "777888999", "errorCode": "NOT_FOUND", "error": "已下架"}"""
        val errRow = Apify1688Normalizer.normalize(mapper.readTree(errJson)) as Normalized1688Row.ErrorRow
        assertThat(errRow.errorCode).isEqualTo("NOT_FOUND")
        assertThat(errRow.errorMessage).isEqualTo("已下架")

        val missingId = Apify1688Normalizer.normalize(mapper.readTree("""{"title":"no id"}""")) as Normalized1688Row.ErrorRow
        assertThat(missingId.errorCode).isEqualTo("MISSING_OFFER_ID")
    }

    @Test
    fun `normalizer parses real Apify details-view sample without losing unpictured variants`() {
        val sampleJson = """
            [{"imageUrl":"https://cbu01.alicdn.com/img/ibank/O1CN01EvCDzr1fkCoFb7MAD_!!2221588874044-0-cib.jpg","title":"披萨铲不锈钢蛋糕铲披萨刀披萨饼铲子烘焙工具刀蛋糕铲刀","price":2.38,"priceTiers":[],"minOrderQuantity":1,"stockAvailable":49907,"soldOut":false,"wantToBuy":null,"dropshippingSupported":false,"mixedWholesale":{"supported":true,"minQuantity":null,"minAmountCny":null},"variants":[{"name":"不锈钢加厚款带齿铲【长柄】","imageUrl":"https://cbu01.alicdn.com/img/ibank/O1CN01ewXU8L1fkCptuLK1u_!!2221588874044-0-cib.jpg"},{"name":"不锈钢加厚款带齿铲【短柄】","imageUrl":"https://cbu01.alicdn.com/img/ibank/O1CN011L7YFN1fkCptfwPEz_!!2221588874044-0-cib.jpg"},{"name":"不锈钢加厚款三角铲","imageUrl":"https://cbu01.alicdn.com/img/ibank/O1CN017k6mDi1fkCpuQecgr_!!2221588874044-0-cib.jpg"}],"variantOptions":[{"name":"规格","values":["不锈钢加厚款带齿铲【长柄】","不锈钢加厚款带齿铲【短柄】","不锈钢普通款款带齿铲【长柄】","不锈钢普通款带齿铲【短柄】","不锈钢加厚款三角铲"]}],"attributes":[{"name":"品牌","value":"其它"},{"name":"是否进口","value":"否"},{"name":"货号","value":"075Z5H37406860"},{"name":"产品上市时间","value":"2018年"},{"name":"产地","value":"20213"},{"name":"规格","value":"不锈钢加厚款带齿铲【长柄】,不锈钢加厚款带齿铲【短柄】,不锈钢普通款款带齿铲【长柄】,不锈钢普通款带齿铲【短柄】,不锈钢加厚款三角铲"},{"name":"是否跨境出口专供货源","value":"否"},{"name":"风格","value":"20213"},{"name":"是否有专利","value":"否"}],"videoUrl":null,"shipsFrom":"广东揭阳","deliveryDays":2,"unitWeightKg":0.07,"shippingFeeCny":5,"freeShippingFromQuantity":null,"buyerProtections":["严选品质不符包赔","严选晚发必赔","退货包运费","极速退款","极速开票"],"promotions":[],"descriptionImages":["https://cbu01.alicdn.com/img/ibank/O1CN016QJEus1fkCpu0EedX_!!2221588874044-0-cib.jpg?__r__=1781096829228","https://cbu01.alicdn.com/img/ibank/O1CN01o4asye1fkCptdFML0_!!2221588874044-0-cib.jpg?__r__=1781096829228","https://cbu01.alicdn.com/img/ibank/O1CN01F4la6C1fkCpuPli1A_!!2221588874044-0-cib.jpg?__r__=1781096829228","https://cbu01.alicdn.com/img/ibank/O1CN01WsBd201fkCptdVqXg_!!2221588874044-0-cib.jpg?__r__=1781096853760","https://cbu01.alicdn.com/img/ibank/O1CN015RP6jx1fkCpu9snlL_!!2221588874044-0-cib.jpg?__r__=1781096853760","https://cbu01.alicdn.com/img/ibank/O1CN01ZQKNMA1fkCptdW7CX_!!2221588874044-0-cib.jpg?__r__=1781096853760","https://cbu01.alicdn.com/img/ibank/O1CN01z9nMtc1fkCoFjY8zB_!!2221588874044-0-cib.jpg","https://cbu01.alicdn.com/img/ibank/O1CN01kv3jn41fkCoFEfvaH_!!2221588874044-0-cib.jpg","https://cbu01.alicdn.com/img/ibank/O1CN014PlSyy1fkCoEXtcw7_!!2221588874044-0-cib.jpg","https://cbu01.alicdn.com/img/ibank/O1CN01AtlS051fkCoFMmljS_!!2221588874044-0-cib.jpg","https://cbu01.alicdn.com/img/ibank/O1CN01zcZ9Vq1fkCoFvUWbk_!!2221588874044-0-cib.jpg"],"supplier.companyName":"揭阳市榕城区霖爵五金厂（个体工商户）","supplier.isFactory":true,"url":"https://detail.1688.com/offer/1016049101328.html"}]
        """.trimIndent()

        val arrayNode = mapper.readTree(sampleJson)
        val row = Apify1688Normalizer.normalize(arrayNode[0]) as Normalized1688Row.ProductRow

        assertThat(row.offerId).isEqualTo("1016049101328")
        assertThat(row.title).isEqualTo("披萨铲不锈钢蛋糕铲披萨刀披萨饼铲子烘焙工具刀蛋糕铲刀")
        assertThat(row.brand).isEqualTo("其它")
        assertThat(row.unitWeightKg).isEqualByComparingTo(BigDecimal("0.07"))
        assertThat(row.shippingFeeCny).isEqualByComparingTo(BigDecimal("5"))
        assertThat(row.minOrderQuantity).isEqualTo(1)
        assertThat(row.dropshippingSupported).isFalse()
        assertThat(row.mainImageUrls).containsExactly(
            "https://cbu01.alicdn.com/img/ibank/O1CN01EvCDzr1fkCoFb7MAD_!!2221588874044-0-cib.jpg",
        )
        assertThat(row.detailImageUrls).hasSize(11)
        assertThat(row.supplier.companyName).isEqualTo("揭阳市榕城区霖爵五金厂（个体工商户）")
        assertThat(row.supplier.isFactory).isTrue()
        assertThat(row.supplier.shipsFrom).isEqualTo("广东揭阳")

        // All 5 variantOptions preserved even though only 3 variants carry images
        assertThat(row.skuDrafts).hasSize(5)
        assertThat(row.skuDrafts).allSatisfy { sku ->
            assertThat(sku.costPriceCny).isEqualByComparingTo(BigDecimal("2.38"))
            assertThat(sku.specs).containsKey("规格")
        }
        assertThat(row.skuDrafts.count { !it.imageUrl.isNullOrBlank() }).isEqualTo(3)
        assertThat(row.skuDrafts.count { it.imageUrl == null }).isEqualTo(2)
        assertThat(row.specMappings.map { it.sourceAxisName }).containsExactly("规格")
    }
}
