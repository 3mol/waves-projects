package cc.miaooo.waves.task.handler

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.goods.client.GoodsFeignClient
import cc.miaooo.waves.goods.client.dto.CreateSingleSkuClientRequest
import cc.miaooo.waves.goods.client.dto.GoodsClientResponse
import cc.miaooo.waves.goods.client.dto.SkuClientResponse
import cc.miaooo.waves.task.excel.XlsxWriter
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.math.BigDecimal

class GoodsSkuImporterTest {

    @Test
    fun `parse maps xlsx to rows`() {
        val xlsx = buildXlsx(
            headers = listOf("skuCode", "name", "price", "spuCode"),
            rows = listOf(
                listOf("SKU-A", "Apple", 12.5, "SPU-1"),
                listOf("SKU-B", "Banana", 0.5, "SPU-2"),
            ),
        )
        val importer = GoodsSkuImporter(OkFeign)

        val parsed = importer.parse(ByteArrayInputStream(xlsx))

        assertThat(parsed).hasSize(2)
        assertThat(parsed[0].skuCode).isEqualTo("SKU-A")
        assertThat(parsed[0].name).isEqualTo("Apple")
        assertThat(parsed[0].price).isEqualByComparingTo("12.5")
        assertThat(parsed[0].spuCode).isEqualTo("SPU-1")
    }

    @Test
    fun `parse fails on missing required header`() {
        val xlsx = buildXlsx(
            headers = listOf("skuCode", "name", "price"),
            rows = listOf(listOf("SKU-A", "Apple", 1.0)),
        )
        val importer = GoodsSkuImporter(OkFeign)

        assertThatThrownBy { importer.parse(ByteArrayInputStream(xlsx)) }
            .hasMessageContaining("spuCode")
    }

    @Test
    fun `validate flags missing fields, bad price, intra-file duplicates`() {
        val importer = GoodsSkuImporter(OkFeign)
        val rows = listOf(
            validRow(2, skuCode = "SKU-A"),
            validRow(3, price = BigDecimal.ZERO),
            validRow(4, skuCode = ""),
            validRow(5, skuCode = "SKU-A"),
        )

        val violations = importer.validate(rows)

        assertThat(violations).hasSize(3)
        assertThat(violations.any { it.rowIndex == 3 && it.field == "price" }).isTrue()
        assertThat(violations.any { it.rowIndex == 4 && it.field == "skuCode" }).isTrue()
        assertThat(violations.any {
            it.rowIndex == 5 && it.field == "skuCode" && it.reason.contains("第 2 行")
        }).isTrue()
        assertThat(violations.any { it.rowIndex == 2 }).isFalse()
    }

    @Test
    fun `execute returns Success when feign returns 200`() {
        val importer = GoodsSkuImporter(OkFeign)
        val result = importer.execute(validRow(2, skuCode = "SKU-A"))
        assertThat(result).isInstanceOf(ImportRowResult.Success::class.java)
    }

    @Test
    fun `execute returns Failure when feign returns non-200`() {
        val importer = GoodsSkuImporter(ErrorFeign(code = 4001, message = "duplicate"))
        val result = importer.execute(validRow(2))
        assertThat(result).isInstanceOf(ImportRowResult.Failure::class.java)
        assertThat((result as ImportRowResult.Failure).reason).contains("4001", "duplicate")
    }

    @Test
    fun `execute absorbs feign exception as Failure`() {
        val importer = GoodsSkuImporter(ThrowingFeign(RuntimeException("conn refused")))
        val result = importer.execute(validRow(2))
        assertThat(result).isInstanceOf(ImportRowResult.Failure::class.java)
        assertThat((result as ImportRowResult.Failure).reason).contains("conn refused")
    }

    // ---------- helpers ----------

    private fun buildXlsx(headers: List<String>, rows: List<List<Any>>): ByteArray {
        val out = ByteArrayOutputStream()
        XlsxWriter.write(out, "data", headers) { appender ->
            rows.forEach { appender.addRow(it) }
        }
        return out.toByteArray()
    }

    private fun validRow(
        rowIndex: Int,
        skuCode: String = "SKU-X",
        name: String = "Name",
        spuCode: String = "SPU-1",
        price: BigDecimal = BigDecimal.TEN,
    ) = GoodsSkuImporter.Row(
        rowIndex = rowIndex,
        skuCode = skuCode,
        name = name,
        spuCode = spuCode,
        price = price,
    )

    private object OkFeign : GoodsFeignClient {
        override fun listSkus(): ResponseDto<List<SkuClientResponse>> = ResponseDto.success(emptyList())
        override fun getSkuById(id: Long): ResponseDto<SkuClientResponse> =
            ResponseDto.success(SkuClientResponse(id = id))
        override fun createSingleSku(request: CreateSingleSkuClientRequest): ResponseDto<SkuClientResponse> =
            ResponseDto.success(SkuClientResponse(skuCode = request.skuCode))
        override fun listOnSaleGoods(): ResponseDto<List<GoodsClientResponse>> = ResponseDto.success(emptyList())
        override fun getGoodsByPlatformSku(platformSku: String): ResponseDto<GoodsClientResponse> =
            ResponseDto.success(GoodsClientResponse(platformSku = platformSku))
    }

    private class ErrorFeign(private val code: Int, private val message: String) : GoodsFeignClient {
        override fun listSkus(): ResponseDto<List<SkuClientResponse>> = ResponseDto.success(emptyList())
        override fun getSkuById(id: Long): ResponseDto<SkuClientResponse> =
            ResponseDto.success(SkuClientResponse(id = id))
        override fun createSingleSku(request: CreateSingleSkuClientRequest): ResponseDto<SkuClientResponse> =
            ResponseDto.error(code, message)
        override fun listOnSaleGoods(): ResponseDto<List<GoodsClientResponse>> = ResponseDto.error(code, message)
        override fun getGoodsByPlatformSku(platformSku: String): ResponseDto<GoodsClientResponse> =
            ResponseDto.error(code, message)
    }

    private class ThrowingFeign(private val e: RuntimeException) : GoodsFeignClient {
        override fun listSkus(): ResponseDto<List<SkuClientResponse>> = ResponseDto.success(emptyList())
        override fun getSkuById(id: Long): ResponseDto<SkuClientResponse> =
            ResponseDto.success(SkuClientResponse(id = id))
        override fun createSingleSku(request: CreateSingleSkuClientRequest): ResponseDto<SkuClientResponse> = throw e
        override fun listOnSaleGoods(): ResponseDto<List<GoodsClientResponse>> = throw e
        override fun getGoodsByPlatformSku(platformSku: String): ResponseDto<GoodsClientResponse> = throw e
    }
}
