package cc.miaooo.waves.goods.client

import cc.miaooo.waves.goods.client.dto.CreateSingleSkuClientRequest
import cc.miaooo.waves.goods.client.dto.GoodsClientResponse
import cc.miaooo.waves.goods.client.dto.SkuClientResponse
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.cloud.openfeign.FeignClient
import org.springframework.core.annotation.AnnotatedElementUtils
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMethod
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import java.math.BigDecimal
import kotlin.reflect.KClass
import kotlin.reflect.full.memberProperties

/**
 * goods-client 契约快照（#26）：本模块是 waves-task（批量导入）/ waves-order-sync
 * （平台单同步）与 goods 服务的唯一契约面，之前 0 测试——契约漂移要到本地 E2E 才暴露。
 *
 * 三层守护：
 * 1. Feign 接口方法集合 + HTTP 方法 + 路径 + PathVariable 名（改坏路径立刻红）；
 * 2. DTO 字段名集合精确快照（后端 DTO 增删改字段立刻红）；
 * 3. 全字段填充实例的 Jackson round-trip（序列化形状与反序列化重建均锁定）。
 */
class GoodsClientContractTest {

    private val mapper = jacksonObjectMapper()

    // ---- 1. Feign 接口契约 ----

    @Test
    fun `feign client targets waves-goods`() {
        val feign = GoodsFeignClient::class.java.getAnnotation(FeignClient::class.java)
        assertThat(feign).isNotNull
        assertThat(feign.name).isEqualTo("waves-goods")
    }

    @Test
    fun `endpoint method set is exactly the documented contract`() {
        val methods = GoodsFeignClient::class.java.declaredMethods.associateBy { it.name }

        assertThat(methods.keys).containsExactlyInAnyOrder(
            "listSkus",
            "getSkuById",
            "createSingleSku",
            "listOnSaleGoods",
            "getGoodsByPlatformSku",
            "listGoodsBySkuCode",
            "listGoodsByShop",
            "getGoodsByShopAndPlatformSku",
        )
        assertThatEndpoint(methods, "listSkus", RequestMethod.GET, "/api/sku")
        assertThatEndpoint(methods, "getSkuById", RequestMethod.GET, "/api/sku/{id}")
        assertThatEndpoint(methods, "createSingleSku", RequestMethod.POST, "/api/sku/single")
        assertThatEndpoint(methods, "listOnSaleGoods", RequestMethod.GET, "/api/goods/on-sale")
        assertThatEndpoint(methods, "getGoodsByPlatformSku", RequestMethod.GET, "/api/goods/by-platform-sku/{platformSku}")
        assertThatEndpoint(methods, "listGoodsBySkuCode", RequestMethod.GET, "/api/goods/by-sku/{skuCode}")
        assertThatEndpoint(methods, "listGoodsByShop", RequestMethod.GET, "/api/goods/by-shop/{shopCode}")
        assertThatEndpoint(
            methods,
            "getGoodsByShopAndPlatformSku",
            RequestMethod.GET,
            "/api/goods/by-shop/{shopCode}/platform-sku/{platformSku}",
        )
    }

    @Test
    fun `path variables are explicitly named`() {
        val methods = GoodsFeignClient::class.java.declaredMethods.associateBy { it.name }

        assertThat(pathVariableNames(methods["getSkuById"]!!)).containsExactly("id")
        assertThat(pathVariableNames(methods["getGoodsByPlatformSku"]!!)).containsExactly("platformSku")
        assertThat(pathVariableNames(methods["listGoodsBySkuCode"]!!)).containsExactly("skuCode")
        assertThat(pathVariableNames(methods["listGoodsByShop"]!!)).containsExactly("shopCode")
        assertThat(methods["listGoodsByShop"]!!.parameters[1].getAnnotation(RequestParam::class.java)?.value)
            .isEqualTo("salesStatus")
        assertThat(pathVariableNames(methods["getGoodsByShopAndPlatformSku"]!!))
            .containsExactly("shopCode", "platformSku")
    }

    // ---- 2. DTO 字段快照 ----

    @Test
    fun `dto field names match the goods service contract`() {
        assertThatFieldNames(
            SkuClientResponse::class,
            listOf("id", "skuCode", "name", "price"),
        )
        assertThatFieldNames(
            GoodsClientResponse::class,
            listOf("id", "shopCode", "platformSku", "salesPlatform", "salesStatus", "relatedSkuCode", "name"),
        )
        assertThatFieldNames(
            CreateSingleSkuClientRequest::class,
            listOf("spuCode", "skuCode", "name", "price"),
        )
    }

    // ---- 3. 序列化 round-trip ----

    @Test
    fun `dto instances round-trip through json`() {
        val sku = SkuClientResponse(id = 7, skuCode = "SKU-1", name = "测试SKU", price = BigDecimal("12.34"))
        val goods = GoodsClientResponse(
            id = 9,
            shopCode = "AMZ-US-1",
            platformSku = "PS-1",
            salesPlatform = "AMAZON",
            salesStatus = cc.miaooo.waves.common.enum.SalesStatus.ON_SALE,
            relatedSkuCode = "SKU-1",
            name = "测试商品",
        )
        val request = CreateSingleSkuClientRequest(
            spuCode = "SPU-1", skuCode = "SKU-1", name = "测试SKU", price = BigDecimal("9.99"),
        )

        listOf(sku, goods, request).forEach { original ->
            val json = mapper.writeValueAsString(original)
            @Suppress("UNCHECKED_CAST")
            val roundTripped = mapper.readValue(json, original::class.java as Class<Any>)
            assertThat(roundTripped).isEqualTo(original)
        }
    }

    @Test
    fun `json payload exposes exactly the snapshot fields`() {
        val json = mapper.readTree(
            mapper.writeValueAsString(SkuClientResponse(id = 7, skuCode = "SKU-1", name = "n", price = BigDecimal.ONE)),
        )
        assertThat(json.fieldNames().asSequence().toSet())
            .containsExactlyInAnyOrder("id", "skuCode", "name", "price")
    }
}

/** 断言方法上的合并 @RequestMapping（解析 @GetMapping/@PostMapping 组合注解后的真实 HTTP 方法与路径）。 */
internal fun assertThatEndpoint(
    methods: Map<String, java.lang.reflect.Method>,
    name: String,
    httpMethod: RequestMethod,
    path: String,
) {
    val mapping = AnnotatedElementUtils.findMergedAnnotation(methods[name], RequestMapping::class.java)
    assertThat(mapping).isNotNull
    assertThat(mapping.method.single()).isEqualTo(httpMethod)
    assertThat(mapping.path.single()).isEqualTo(path)
}

internal fun pathVariableNames(method: java.lang.reflect.Method): List<String> =
    method.parameters.mapNotNull { it.getAnnotation(PathVariable::class.java)?.value }
        .also { assertThat(it).isNotEmpty }

internal fun assertThatFieldNames(dto: KClass<*>, expected: List<String>) {
    assertThat(dto.memberProperties.map { it.name })
        .containsExactlyInAnyOrderElementsOf(expected)
}
