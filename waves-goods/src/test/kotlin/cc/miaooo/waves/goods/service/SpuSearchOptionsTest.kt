package cc.miaooo.waves.goods.service

import cc.miaooo.waves.goods.entity.Spu
import cc.miaooo.waves.goods.repository.InMemorySpuRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.junit.jupiter.MockitoExtension

@Tag("goods")
@ExtendWith(MockitoExtension::class)
class SpuSearchOptionsTest {

    @Mock
    private lateinit var categoryService: CategoryService

    @Mock
    private lateinit var attributeDefService: AttributeDefService

    @Mock
    private lateinit var attributeGroupService: AttributeGroupService

    @Mock
    private lateinit var skuService: SkuService

    private fun service(): Triple<SpuService, InMemorySpuRepository, MutableList<String>> {
        val repository = InMemorySpuRepository()
        val saved = mutableListOf<String>()
        listOf(
            "SPU-RED" to "红色加厚",
            "SPU-BLUE" to "蓝色轻薄",
            "SPU-GREEN" to "绿色常规",
            "OTHER-001" to "红色配件",
        ).forEach { (code, name) ->
            repository.save(Spu().apply { spuCode = code; this.name = name })
            saved += code
        }
        return Triple(SpuService(repository, categoryService, attributeDefService, attributeGroupService, skuService), repository, saved)
    }

    @Test
    @DisplayName("模糊检索：code 前缀命中并忽略大小写")
    fun shouldMatchByCodeIgnoreCase() {
        val (spuService, _, _) = service()

        val options = spuService.searchOptions("spu-red", 10)

        assertEquals(listOf("SPU-RED"), options.map { it.spuCode })
        assertEquals("红色加厚", options[0].name)
    }

    @Test
    @DisplayName("模糊检索：名称包含命中（跨前缀）")
    fun shouldMatchByName() {
        val (spuService, _, _) = service()

        val options = spuService.searchOptions("红色", 10)

        assertEquals(setOf("SPU-RED", "OTHER-001"), options.map { it.spuCode }.toSet())
    }

    @Test
    @DisplayName("模糊检索：limit 截断")
    fun shouldApplyLimit() {
        val (spuService, _, _) = service()

        val options = spuService.searchOptions("SPU", 2)

        assertEquals(2, options.size)
    }

    @Test
    @DisplayName("模糊检索：空 keyword 返回前 limit 条")
    fun shouldReturnFirstBatchForEmptyKeyword() {
        val (spuService, _, _) = service()

        val options = spuService.searchOptions("", 3)

        assertEquals(3, options.size)
    }

    @Test
    @DisplayName("精确选项：code 全等命中，不受模糊 limit 截断影响")
    fun shouldExactMatchByCode() {
        val (spuService, repository, _) = service()
        // SPU-1 存在，同时存在多个前缀相近的编码（模糊检索被 limit 截断的场景）
        repository.save(Spu().apply { spuCode = "SPU-1"; name = "目标" })
        (10..19).forEach { i ->
            repository.save(Spu().apply { spuCode = "SPU-1$i"; name = "填充$i" })
        }

        // 精确模式直接按全等查库，与截断无关
        assertEquals("SPU-1", spuService.exactOption("SPU-1")?.spuCode)
        assertEquals("目标", spuService.exactOption("SPU-1")?.name)
        // 全等语义：前缀相近不算命中
        assertEquals(null, spuService.exactOption("SPU-1X"))
    }

    @Test
    @DisplayName("精确选项：不存在返回 null，空串返回 null")
    fun shouldReturnNullWhenExactMiss() {
        val (spuService, _, _) = service()

        assertEquals(null, spuService.exactOption("NOPE"))
        assertEquals(null, spuService.exactOption(""))
    }
}
