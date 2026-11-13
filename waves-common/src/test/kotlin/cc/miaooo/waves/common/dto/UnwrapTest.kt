package cc.miaooo.waves.common.dto

import cc.miaooo.waves.common.exception.BusinessException
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class UnwrapTest {

    @Test
    fun `success response returns data`() {
        val response: ResponseDto<List<String>> = ResponseDto.success(listOf("a", "b"))

        val data = response.unwrapOrThrow()

        assertThat(data).containsExactly("a", "b")
    }

    @Test
    fun `non-200 code throws BusinessException carrying upstream code and message`() {
        val response: ResponseDto<List<String>> = ResponseDto.error(1019, "商品不可售")

        val ex = assertThrows(BusinessException::class.java) { response.unwrapOrThrow() }

        assertThat(ex.code).isEqualTo(1019)
        assertThat(ex.message).isEqualTo("商品不可售")
    }

    @Test
    fun `null data with 200 code throws BusinessException as contract violation`() {
        val response: ResponseDto<List<String>> = ResponseDto.success(null)

        val ex = assertThrows(BusinessException::class.java) { response.unwrapOrThrow() }

        assertThat(ex.code).isEqualTo(500)
        assertThat(ex.message).contains("data 为 null")
    }
}
