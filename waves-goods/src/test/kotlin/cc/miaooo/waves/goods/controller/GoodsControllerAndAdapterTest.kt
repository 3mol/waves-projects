package cc.miaooo.waves.goods.controller

import cc.miaooo.waves.base.client.BaseShopFeignClient
import cc.miaooo.waves.base.client.dto.ShopClientResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.enum.SalesStatus
import cc.miaooo.waves.common.exception.CommonGlobalExceptionHandler
import cc.miaooo.waves.goods.dto.CreateGoodsRequest
import cc.miaooo.waves.goods.entity.Goods
import cc.miaooo.waves.goods.repository.InMemoryAttributeDefRepository
import cc.miaooo.waves.goods.repository.InMemoryAttributeGroupRepository
import cc.miaooo.waves.goods.repository.InMemoryCategoryRepository
import cc.miaooo.waves.goods.repository.InMemoryGoodsRepository
import cc.miaooo.waves.goods.repository.InMemorySkuRepository
import cc.miaooo.waves.goods.repository.InMemorySpuRepository
import cc.miaooo.waves.goods.repository.jpa.JpaGoodsRepositoryAdapter
import cc.miaooo.waves.goods.repository.jpa.JpaGoodsRepositoryInner
import cc.miaooo.waves.goods.service.AttributeDefService
import cc.miaooo.waves.goods.service.AttributeGroupService
import cc.miaooo.waves.goods.service.CategoryService
import cc.miaooo.waves.goods.service.FeignGoodsBaseShopValidator
import cc.miaooo.waves.goods.service.GoodsService
import cc.miaooo.waves.goods.service.SkuService
import cc.miaooo.waves.goods.service.SpuService
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.PageRequest
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders

class GoodsControllerAndAdapterTest {

    @Test
    fun `controller shop endpoints and bind-shop work end to end`() {
        val goodsRepo = InMemoryGoodsRepository()
        val attrDef = AttributeDefService(InMemoryAttributeDefRepository())
        val attrGroup = AttributeGroupService(InMemoryAttributeGroupRepository(), attrDef)
        val skuService = SkuService(InMemorySkuRepository(), attrDef, attrGroup)
        val cat = CategoryService(InMemoryCategoryRepository())
        SpuService(InMemorySpuRepository(), cat, attrDef, attrGroup, skuService)
        val goodsService = GoodsService(goodsRepo, attrDef, attrGroup, skuService)

        val created = goodsService.createGoods(
            CreateGoodsRequest(
                shopCode = "AMZ-US-1",
                platformSku = "PS-100",
                salesId = "SID-100",
                name = "测试品",
                salesPlatform = "AMAZON",
            ),
        )

        val mockMvc = MockMvcBuilders
            .standaloneSetup(GoodsController(goodsService))
            .setControllerAdvice(CommonGlobalExceptionHandler())
            .build()

        mockMvc.perform(get("/api/goods").param("shopCode", "amz-us-1").param("salesStatus", "DRAFT"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data.content[0].shopCode").value("AMZ-US-1"))

        mockMvc.perform(get("/api/goods/by-shop/amz-us-1").param("salesStatus", "DRAFT"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data[0].platformSku").value("PS-100"))

        mockMvc.perform(get("/api/goods/by-shop/amz-us-1/platform-sku/PS-100"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data.shopCode").value("AMZ-US-1"))

        mockMvc.perform(
            put("/api/goods/${created.id}/bind-shop")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"shopCode":"AMZ-US-2"}"""),
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data.shopCode").value("AMZ-US-2"))
    }

    @Test
    fun `jpa goods repository adapter delegates shop queries and search`() {
        val inner = mock(JpaGoodsRepositoryInner::class.java)
        val adapter = JpaGoodsRepositoryAdapter(inner)
        val entity = Goods().apply {
            shopCode = "AMZ-US-1"
            platformSku = "PS-1"
        }
        val pageable = PageRequest.of(0, 20)

        `when`(inner.findByShopCodeAndPlatformSku("AMZ-US-1", "PS-1")).thenReturn(entity)
        `when`(inner.existsByShopCodeAndPlatformSku("AMZ-US-1", "PS-1")).thenReturn(true)
        `when`(inner.findByPlatformSku("PS-1")).thenReturn(listOf(entity))
        `when`(inner.findByShopCodeOrderByIdDesc("AMZ-US-1")).thenReturn(listOf(entity))
        `when`(inner.findByShopCodeAndSalesStatusOrderByIdDesc("AMZ-US-1", SalesStatus.ON_SALE)).thenReturn(listOf(entity))
        `when`(inner.search("AMZ-US-1", "AMAZON", SalesStatus.ON_SALE, pageable)).thenReturn(PageImpl(listOf(entity)))

        assertThat(adapter.findByShopCodeAndPlatformSku("AMZ-US-1", "PS-1")).isSameAs(entity)
        assertThat(adapter.existsByShopCodeAndPlatformSku("AMZ-US-1", "PS-1")).isTrue()
        assertThat(adapter.listByPlatformSku("PS-1")).containsExactly(entity)
        assertThat(adapter.listByShopCode("AMZ-US-1", null)).containsExactly(entity)
        assertThat(adapter.listByShopCode("AMZ-US-1", SalesStatus.ON_SALE)).containsExactly(entity)
        assertThat(adapter.search("AMZ-US-1", "AMAZON", SalesStatus.ON_SALE, pageable).content).containsExactly(entity)
    }

    @Test
    fun `feign shop validator returns null when disabled and unwraps when enabled`() {
        val feignClient = mock(BaseShopFeignClient::class.java)
        val disabled = FeignGoodsBaseShopValidator(feignClient, validationEnabled = false)
        assertThat(disabled.resolveShop("AMZ-US-1")).isNull()

        val shop = ShopClientResponse(1L, "AMZ-US-1", "Amazon US", SalesPlatform.AMAZON, "US", 1)
        `when`(feignClient.getByShopCode("AMZ-US-1")).thenReturn(ResponseDto.success(shop))
        val enabled = FeignGoodsBaseShopValidator(feignClient, validationEnabled = true)
        assertThat(enabled.resolveShop("AMZ-US-1")).isEqualTo(shop)
        verify(feignClient).getByShopCode("AMZ-US-1")
    }
}
