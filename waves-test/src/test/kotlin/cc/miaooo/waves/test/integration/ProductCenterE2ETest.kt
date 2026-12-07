package cc.miaooo.waves.test.integration

import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.test.common.AttributeDefResponse
import cc.miaooo.waves.test.common.AttributeGroupResponse
import cc.miaooo.waves.test.common.CategoryResponse
import cc.miaooo.waves.test.common.GoodsResponse
import cc.miaooo.waves.test.common.ServiceUrls
import cc.miaooo.waves.test.common.SkuResponse
import cc.miaooo.waves.test.common.SkuSummaryResponse
import cc.miaooo.waves.test.common.SpuDetailResponse
import cc.miaooo.waves.test.common.SpuResponse
import cc.miaooo.waves.test.common.TestClient
import cc.miaooo.waves.test.common.TestFixture
import cc.miaooo.waves.test.common.assertErrorCode
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.math.BigDecimal

/**
 * 商品中心全链路 E2E（#61，替代原 test-product-center.sh）：
 * 分类 → 属性定义 → 属性组 → SPU → 单品 SKU & 组合品 SKU → 平台 Goods 关联与上架 + 7 个异常错误码。
 * 全部编码经 fixture.code(...) 唯一化，响应 ID 动态提取，支持在持久化 db profile 下幂等反复重跑。
 */
@Tag("integration")
class ProductCenterE2ETest {

    private val goods = TestClient.forService(ServiceUrls.GOODS)
    private val fixture = TestFixture()

    @Test
    fun `full product center hierarchy - category, attributes, SPU, single and bundle SKU, goods link and publish`() {
        val prefix = "PcFull"

        // 0. 创建分类
        val catPhone = fixture.code("CAT-PHONE-$prefix")
        val catEarphone = fixture.code("CAT-EAR-$prefix")
        goods.post<CategoryResponse>("/api/category", mapOf("code" to catPhone, "name" to "手机"))
        goods.post<CategoryResponse>("/api/category", mapOf("code" to catEarphone, "name" to "耳机"))

        val allCategories = goods.getAllPages<CategoryResponse>("/api/category")
        assertThat(allCategories.map { it.code }).contains(catPhone, catEarphone)
        val fetchedCat = goods.get<CategoryResponse>("/api/category/code/$catPhone")
        assertThat(fetchedCat.name).isEqualTo("手机")

        // 1. 创建属性定义（TEXT / NUMBER / ENUM）
        val attrColor = fixture.code("COLOR-$prefix")
        val attrStorage = fixture.code("STORAGE-$prefix")
        val attrWeight = fixture.code("WEIGHT-$prefix")
        val attrLogisticsType = fixture.code("LOGISTICS-TYPE-$prefix")
        val attrAsin = fixture.code("ASIN-$prefix")
        val attrFnsku = fixture.code("FNSKU-$prefix")
        val attrParentAsin = fixture.code("PARENT-ASIN-$prefix")

        goods.post<AttributeDefResponse>(
            "/api/attr-def",
            mapOf("code" to attrColor, "name" to "颜色", "valueType" to "TEXT")
        )
        goods.post<AttributeDefResponse>(
            "/api/attr-def",
            mapOf("code" to attrStorage, "name" to "存储容量", "valueType" to "TEXT")
        )
        goods.post<AttributeDefResponse>(
            "/api/attr-def",
            mapOf("code" to attrWeight, "name" to "重量", "valueType" to "NUMBER", "unit" to "kg")
        )
        goods.post<AttributeDefResponse>(
            "/api/attr-def",
            mapOf(
                "code" to attrLogisticsType,
                "name" to "物流类型",
                "valueType" to "ENUM",
                "options" to listOf("带电", "普货", "液体")
            )
        )
        goods.post<AttributeDefResponse>(
            "/api/attr-def",
            mapOf("code" to attrAsin, "name" to "ASIN", "valueType" to "TEXT")
        )
        goods.post<AttributeDefResponse>(
            "/api/attr-def",
            mapOf("code" to attrFnsku, "name" to "FNSKU", "valueType" to "TEXT")
        )
        goods.post<AttributeDefResponse>(
            "/api/attr-def",
            mapOf("code" to attrParentAsin, "name" to "父ASIN", "valueType" to "TEXT")
        )

        val allAttrDefs = goods.getAllPages<AttributeDefResponse>("/api/attr-def")
        assertThat(allAttrDefs.map { it.code }).contains(
            attrColor, attrStorage, attrWeight, attrLogisticsType, attrAsin, attrFnsku, attrParentAsin
        )

        // 2. 创建属性组
        val grpPhoneSpecs = fixture.code("PHONE-SPECS-$prefix")
        val grpLogistics = fixture.code("LOGISTICS-$prefix")
        val grpAmazonAttrs = fixture.code("AMAZON-ATTRS-$prefix")

        goods.post<AttributeGroupResponse>(
            "/api/attr-group",
            mapOf(
                "groupCode" to grpPhoneSpecs,
                "name" to "手机规格",
                "items" to listOf(
                    mapOf("attributeCode" to attrColor, "required" to false),
                    mapOf("attributeCode" to attrStorage, "required" to true),
                )
            )
        )
        goods.post<AttributeGroupResponse>(
            "/api/attr-group",
            mapOf(
                "groupCode" to grpLogistics,
                "name" to "物流属性",
                "items" to listOf(
                    mapOf("attributeCode" to attrWeight, "required" to true),
                    mapOf("attributeCode" to attrLogisticsType, "required" to true),
                )
            )
        )
        goods.post<AttributeGroupResponse>(
            "/api/attr-group",
            mapOf(
                "groupCode" to grpAmazonAttrs,
                "name" to "Amazon平台属性",
                "items" to listOf(
                    mapOf("attributeCode" to attrAsin, "required" to true),
                    mapOf("attributeCode" to attrParentAsin, "required" to false),
                    mapOf("attributeCode" to attrFnsku, "required" to false),
                )
            )
        )

        val allGroups = goods.getAllPages<AttributeGroupResponse>("/api/attr-group")
        assertThat(allGroups.map { it.groupCode }).contains(grpPhoneSpecs, grpLogistics, grpAmazonAttrs)

        // 3. 创建 SPU
        val spuIp15 = fixture.code("IP15-$prefix")
        val spuAirpods = fixture.code("AIRPODS-$prefix")
        val createdSpu1 = goods.post<SpuResponse>(
            "/api/spu",
            mapOf(
                "spuCode" to spuIp15,
                "name" to "iPhone 15",
                "description" to "Apple iPhone 15",
                "categoryCode" to catPhone,
                "brand" to "Apple",
                "attributeGroupCodes" to listOf(grpPhoneSpecs, grpLogistics),
            )
        )
        val spuIp15Id = requireNotNull(createdSpu1.id)

        goods.post<SpuResponse>(
            "/api/spu",
            mapOf(
                "spuCode" to spuAirpods,
                "name" to "AirPods Pro",
                "categoryCode" to catEarphone,
                "brand" to "Apple",
                "attributeGroupCodes" to listOf(grpLogistics),
            )
        )

        val allSpus = goods.getAllPages<SpuResponse>("/api/spu")
        assertThat(allSpus.map { it.spuCode }).contains(spuIp15, spuAirpods)
        val spuDetail = goods.get<SpuDetailResponse>("/api/spu/$spuIp15Id")
        assertThat(spuDetail.spuCode).isEqualTo(spuIp15)
        assertThat(spuDetail.resolvedAttributes.map { it.code }).contains(attrColor, attrStorage, attrWeight, attrLogisticsType)

        // 4. 创建单品 SKU
        val skuIp15 = fixture.code("IP15-BLK-128-$prefix")
        val skuAirpods = fixture.code("AIRPODS-WHT-$prefix")
        val createdSku1 = goods.post<SkuResponse>(
            "/api/sku/single",
            mapOf(
                "spuCode" to spuIp15,
                "skuCode" to skuIp15,
                "name" to "iPhone 15, 黑色, 128GB",
                "price" to BigDecimal("5999"),
                "attributes" to listOf(
                    mapOf("code" to attrColor, "value" to "黑色"),
                    mapOf("code" to attrStorage, "value" to "128GB"),
                    mapOf("code" to attrWeight, "value" to "0.171"),
                    mapOf("code" to attrLogisticsType, "value" to "带电"),
                )
            )
        )
        val skuIp15Id = requireNotNull(createdSku1.id)

        val createdSku2 = goods.post<SkuResponse>(
            "/api/sku/single",
            mapOf(
                "spuCode" to spuAirpods,
                "skuCode" to skuAirpods,
                "name" to "AirPods Pro, 白色",
                "price" to BigDecimal("1899"),
                "attributes" to listOf(
                    mapOf("code" to attrWeight, "value" to "0.056"),
                    mapOf("code" to attrLogisticsType, "value" to "普货"),
                )
            )
        )
        val skuAirpodsId = requireNotNull(createdSku2.id)

        val allSkus = goods.getList<SkuResponse>("/api/sku")
        assertThat(allSkus.map { it.skuCode }).contains(skuIp15, skuAirpods)
        val ip15Skus = goods.getList<SkuSummaryResponse>("/api/sku/by-spu/$spuIp15")
        assertThat(ip15Skus.map { it.skuCode }).containsExactly(skuIp15)

        // 5. 创建组合品 SKU（动态引用上面生成的单品 SKU ID）
        val skuBundle = fixture.code("IP15-BUNDLE-$prefix")
        val createdBundle = goods.post<SkuResponse>(
            "/api/sku/bundle",
            mapOf(
                "spuCode" to spuIp15,
                "skuCode" to skuBundle,
                "name" to "iPhone 15 + AirPods Pro 套装",
                "price" to BigDecimal("6999"),
                "components" to listOf(
                    mapOf("componentSkuId" to skuIp15Id, "quantity" to 1),
                    mapOf("componentSkuId" to skuAirpodsId, "quantity" to 1),
                )
            )
        )
        val skuBundleId = requireNotNull(createdBundle.id)
        val bundleDetail = goods.get<SkuResponse>("/api/sku/$skuBundleId")
        assertThat(bundleDetail.type).isEqualTo("BUNDLE")
        assertThat(bundleDetail.components).hasSize(2)
        assertThat(bundleDetail.components!!.map { it.componentSkuId })
            .containsExactlyInAnyOrder(skuIp15Id, skuAirpodsId)

        // 6. 创建平台上架商品（Goods）：一个已关联 SKU，一个未关联 SKU
        val shopCode = fixture.createShop(prefix, "AMAZON")
        val psLinked = fixture.code("AMZ-LINKED-$prefix")
        val psUnlinked = fixture.code("AMZ-NEW-$prefix")
        val goods1 = goods.post<GoodsResponse>(
            "/api/goods",
            mapOf(
                "shopCode" to shopCode,
                "platformSku" to psLinked,
                "relatedSkuCode" to skuIp15,
                "salesId" to fixture.code("SELL-1-$prefix"),
                "name" to "Apple iPhone 15, 128GB, Black",
                "salesPlatform" to "AMAZON",
                "productAttributeGroupCodes" to listOf(grpPhoneSpecs),
                "productAttributes" to listOf(
                    mapOf("code" to attrColor, "value" to "Black"),
                    mapOf("code" to attrStorage, "value" to "128GB"),
                ),
                "platformAttributeGroupCodes" to listOf(grpAmazonAttrs),
                "platformAttributes" to listOf(
                    mapOf("code" to attrAsin, "value" to "B0CJ1K8XYZ"),
                    mapOf("code" to attrFnsku, "value" to "X001ABCDEF"),
                ),
            )
        )
        val goods1Id = requireNotNull(goods1.id)
        assertThat(goods1.shopCode).isEqualTo(shopCode)

        val goods2 = goods.post<GoodsResponse>(
            "/api/goods",
            mapOf(
                "shopCode" to shopCode,
                "platformSku" to psUnlinked,
                "salesId" to fixture.code("SELL-2-$prefix"),
                "name" to "New Product TBD",
                "salesPlatform" to "AMAZON",
                "productAttributeGroupCodes" to listOf(grpLogistics),
                "productAttributes" to listOf(
                    mapOf("code" to attrWeight, "value" to "0.5"),
                    mapOf("code" to attrLogisticsType, "value" to "普货"),
                ),
                "platformAttributeGroupCodes" to listOf(grpAmazonAttrs),
                "platformAttributes" to listOf(
                    mapOf("code" to attrAsin, "value" to "B0NEW001"),
                ),
            )
        )
        val goods2Id = requireNotNull(goods2.id)

        val allGoods = goods.getAllPages<GoodsResponse>("/api/goods")
        assertThat(allGoods.map { it.platformSku }).contains(psLinked, psUnlinked)

        val goods1Detail = goods.get<GoodsResponse>("/api/goods/$goods1Id")
        assertThat(goods1Detail.productAttributes).isNotEmpty
        assertThat(goods1Detail.platformAttributes).isNotEmpty

        val goodsBySku = goods.getList<GoodsResponse>("/api/goods/by-sku/$skuIp15")
        assertThat(goodsBySku.map { it.platformSku }).contains(psLinked)

        // 7. 关联 SKU & 上架 ON_SALE
        val linkedGoods2 = goods.put<GoodsResponse>(
            "/api/goods/$goods2Id/link-sku",
            mapOf("relatedSkuCode" to skuIp15)
        )
        assertThat(linkedGoods2.relatedSkuCode).isEqualTo(skuIp15)
        assertThat(linkedGoods2.salesStatus).isEqualTo("DRAFT")

        val onSaleGoods1 = goods.put<GoodsResponse>(
            "/api/goods/$goods1Id/status",
            mapOf("salesStatus" to "ON_SALE")
        )
        assertThat(onSaleGoods1.salesStatus).isEqualTo("ON_SALE")
        val onSaleList = goods.getList<GoodsResponse>("/api/goods/on-sale")
        assertThat(onSaleList.map { it.platformSku }).contains(psLinked)
    }

    @Test
    fun `product center validation and duplicate business error codes`() {
        val prefix = "PcErr"
        val catCode = fixture.code("CAT-$prefix")
        val attrCode = fixture.code("ATTR-$prefix")
        val groupCode = fixture.code("GRP-$prefix")
        val spuCode = fixture.code("SPU-$prefix")
        val skuCode = fixture.code("SKU-$prefix")
        val platformSku = fixture.code("PSKU-$prefix")

        goods.post<CategoryResponse>("/api/category", mapOf("code" to catCode, "name" to "手机"))
        goods.post<AttributeDefResponse>(
            "/api/attr-def",
            mapOf("code" to attrCode, "name" to "颜色", "valueType" to "TEXT")
        )
        goods.post<AttributeGroupResponse>(
            "/api/attr-group",
            mapOf("groupCode" to groupCode, "name" to "规格", "items" to emptyList<Any>())
        )
        goods.post<SpuResponse>(
            "/api/spu",
            mapOf("spuCode" to spuCode, "name" to "iPhone 15", "categoryCode" to catCode, "brand" to "Apple")
        )
        goods.post<SkuResponse>(
            "/api/sku/single",
            mapOf(
                "spuCode" to spuCode,
                "skuCode" to skuCode,
                "name" to "SKU",
                "price" to BigDecimal("100"),
                "attributes" to emptyList<Any>()
            )
        )
        val shopCode = fixture.createShop(prefix, "AMAZON")
        goods.post<GoodsResponse>(
            "/api/goods",
            mapOf(
                "shopCode" to shopCode,
                "platformSku" to platformSku,
                "salesId" to fixture.code("SELL-$prefix"),
                "name" to "Goods",
                "salesPlatform" to "AMAZON",
            )
        )

        // 1. 重复分类 code → 1017
        assertErrorCode(BusinessException.CATEGORY_CODE_DUPLICATE) {
            goods.post<CategoryResponse>("/api/category", mapOf("code" to catCode, "name" to "重复手机"))
        }

        // 2. 重复属性 code → 1011
        assertErrorCode(BusinessException.ATTR_DEF_CODE_DUPLICATE) {
            goods.post<AttributeDefResponse>("/api/attr-def", mapOf("code" to attrCode, "name" to "重复颜色"))
        }

        // 3. 重复属性组 code → 1013
        assertErrorCode(BusinessException.ATTR_GROUP_CODE_DUPLICATE) {
            goods.post<AttributeGroupResponse>(
                "/api/attr-group",
                mapOf("groupCode" to groupCode, "name" to "重复", "items" to emptyList<Any>())
            )
        }

        // 4. 重复 SPU code → 1005
        assertErrorCode(BusinessException.SPU_CODE_DUPLICATE) {
            goods.post<SpuResponse>(
                "/api/spu",
                mapOf("spuCode" to spuCode, "name" to "重复", "categoryCode" to catCode, "brand" to "Test")
            )
        }

        // 5. 不存在的分类 → 1016
        assertErrorCode(BusinessException.CATEGORY_NOT_FOUND) {
            goods.post<SpuResponse>(
                "/api/spu",
                mapOf(
                    "spuCode" to fixture.code("SPU-BAD-$prefix"),
                    "name" to "测试",
                    "categoryCode" to fixture.code("NOT-EXIST-$prefix"),
                    "brand" to "Test",
                    "attributeGroupCodes" to emptyList<String>(),
                )
            )
        }

        // 6. 重复 SKU code → 1006
        assertErrorCode(BusinessException.SKU_CODE_DUPLICATE) {
            goods.post<SkuResponse>(
                "/api/sku/single",
                mapOf("spuCode" to spuCode, "skuCode" to skuCode, "name" to "重复", "price" to BigDecimal("100"))
            )
        }

        // 7. 同店铺重复平台 SKU → 1002
        assertErrorCode(BusinessException.PLATFORM_SKU_DUPLICATE) {
            goods.post<GoodsResponse>(
                "/api/goods",
                mapOf(
                    "shopCode" to shopCode,
                    "platformSku" to platformSku,
                    "salesId" to fixture.code("S3-$prefix"),
                    "name" to "重复",
                    "salesPlatform" to "AMAZON",
                )
            )
        }
    }
}
