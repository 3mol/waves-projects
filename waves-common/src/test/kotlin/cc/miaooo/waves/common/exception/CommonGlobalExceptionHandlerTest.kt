package cc.miaooo.waves.common.exception

import cc.miaooo.waves.common.dto.ResponseDto
import feign.FeignException
import feign.Request
import feign.Response
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import org.assertj.core.api.Assertions.assertThat
import org.hamcrest.Matchers.containsString
import org.hamcrest.Matchers.startsWith
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.orm.ObjectOptimisticLockingFailureException
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/**
 * 统一异常处理器行为单测（MockMvc standalone，不起 Spring 容器）。
 * 断言与下沉前 waves-order 版 GlobalExceptionHandler 的行为一致，并覆盖新增的兜底分支。
 */
class CommonGlobalExceptionHandlerTest {

    private val meterRegistry = SimpleMeterRegistry()

    private val mockMvc: MockMvc = MockMvcBuilders.standaloneSetup(ThrowingController())
        .setControllerAdvice(
            CommonGlobalExceptionHandler(meterRegistry),
            FeignClientExceptionHandler(meterRegistry),
            OptimisticLockExceptionHandler(),
        )
        .build()

    @RestController
    private class ThrowingController {

        @PostMapping("/validate")
        fun validate(@Valid @RequestBody body: DemoRequest): ResponseDto<String> = ResponseDto.success()

        @GetMapping("/business")
        fun business(): ResponseDto<String> = throw BusinessException(1001, "商品不存在: 1")

        @GetMapping("/feign")
        fun feign(): ResponseDto<String> = throw feignException()

        @GetMapping("/optimistic-lock")
        fun optimisticLock(): ResponseDto<String> =
            throw ObjectOptimisticLockingFailureException("cc.miaooo.waves.demo.DemoEntity", 1L)

        @GetMapping("/required-param")
        fun requiredParam(@RequestParam warehouseCode: String): ResponseDto<String> = ResponseDto.success(warehouseCode)

        @GetMapping("/boom")
        fun boom(): ResponseDto<String> = throw IllegalStateException("boom-detail")
    }

    data class DemoRequest(
        @field:NotBlank(message = "名称不能为空")
        val name: String,
    )

    @Test
    fun `BusinessException maps to ResponseDto with its business code`() {
        mockMvc.perform(get("/business"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(1001))
            .andExpect(jsonPath("$.message").value("商品不存在: 1"))

        assertThat(meterRegistry.counter("waves.http.business.errors", "code", "1001").count())
            .isEqualTo(1.0)
    }

    @Test
    fun `MethodArgumentNotValidException maps to ResponseDto 400 with field errors`() {
        mockMvc.perform(
            post("/validate")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"name": ""}""")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(400))
            .andExpect(jsonPath("$.message").value("name: 名称不能为空"))
    }

    @Test
    fun `FeignException maps to ResponseDto 500 keeping order-version message format`() {
        mockMvc.perform(get("/feign"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(500))
            .andExpect(jsonPath("$.message").value(startsWith("调用外部服务失败: ")))

        assertThat(meterRegistry.counter("waves.http.unexpected.errors", "exception", "FeignException").count())
            .isEqualTo(1.0)
    }

    @Test
    fun `ObjectOptimisticLockingFailureException maps to retryable CONCURRENT_CONFLICT business code not raw 500`() {
        mockMvc.perform(get("/optimistic-lock"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(BusinessException.CONCURRENT_CONFLICT))
            .andExpect(jsonPath("$.message").value(startsWith("并发冲突，操作未生效，请重试: ")))
    }

    @Test
    fun `MissingServletRequestParameterException maps to ResponseDto 400 without unexpected error metric`() {
        mockMvc.perform(get("/required-param"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(400))
            .andExpect(jsonPath("$.message").value("缺少必填请求参数: warehouseCode"))

        assertThat(meterRegistry.find("waves.http.unexpected.errors").counter()).isNull()
    }

    @Test
    fun `unexpected Exception falls back to ResponseDto 500 with exception message`() {
        mockMvc.perform(get("/boom"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(500))
            .andExpect(jsonPath("$.message").value(containsString("服务器内部错误")))
            .andExpect(jsonPath("$.message").value(containsString("boom-detail")))

        assertThat(meterRegistry.counter("waves.http.unexpected.errors", "exception", "IllegalStateException").count())
            .isEqualTo(1.0)
    }

    private companion object {

        fun feignException(): FeignException {
            val request = Request.create(
                Request.HttpMethod.GET,
                "http://waves-goods/api/goods/1",
                emptyMap<String, Collection<String>>(),
                null,
                null,
                null,
            )
            val response = Response.builder()
                .status(503)
                .reason("Service Unavailable")
                .request(request)
                .build()
            return FeignException.errorStatus("GoodsClient#getById", response)
        }
    }
}
