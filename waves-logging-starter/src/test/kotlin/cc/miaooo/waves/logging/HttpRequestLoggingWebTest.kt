package cc.miaooo.waves.logging

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import jakarta.servlet.ServletException
import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.SpringBootConfiguration
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.mock.web.MockMultipartFile
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.web.bind.MethodArgumentNotValidException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RequestPart
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.multipart.MultipartFile

@SpringBootTest(
    classes = [HttpRequestLoggingWebTest.TestApplication::class],
    properties = [
        "waves.logging.http.additional-exclude-paths=/api/demo/skip-me",
    ],
)
@AutoConfigureMockMvc
class HttpRequestLoggingWebTest {

    @Autowired
    private lateinit var mockMvc: MockMvc

    private lateinit var controllerLogger: Logger
    private lateinit var starterSubLoggers: List<Logger>
    private lateinit var controllerAppender: ListAppender<ILoggingEvent>
    private lateinit var starterAppender: ListAppender<ILoggingEvent>

    @BeforeEach
    fun setUp() {
        controllerLogger = LoggerFactory.getLogger(DemoOrderController::class.java) as Logger
        starterSubLoggers = listOf(
            "cc.miaooo.waves.logging.config",
            "cc.miaooo.waves.logging.http",
            "cc.miaooo.waves.logging.kafka",
            "cc.miaooo.waves.logging.support",
        ).map { LoggerFactory.getLogger(it) as Logger }

        controllerAppender = ListAppender<ILoggingEvent>().apply { start() }
        starterAppender = ListAppender<ILoggingEvent>().apply { start() }

        controllerLogger.addAppender(controllerAppender)
        starterSubLoggers.forEach { it.addAppender(starterAppender) }
    }

    @AfterEach
    fun tearDown() {
        controllerLogger.detachAppender(controllerAppender)
        starterSubLoggers.forEach { it.detachAppender(starterAppender) }
    }

    @Test
    fun `logs GET query params request time and duration on target controller logger`() {
        mockMvc.perform(
            get("/api/demo/orders")
                .param("page", "2")
                .param("token", "secret-token-value"),
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.page").value("2"))

        assertThat(starterAppender.list).isEmpty()
        assertThat(controllerAppender.list).hasSize(1)

        val event = controllerAppender.list.single()
        assertThat(event.loggerName).isEqualTo(DemoOrderController::class.java.name)
        assertThat(event.level).isEqualTo(Level.INFO)
        assertThat(event.formattedMessage)
            .contains("method=GET")
            .contains("path=/api/demo/orders")
            .contains("handler=DemoOrderController#list")
            .contains("status=200")
            .contains("requestTime=")
            .contains("durationMs=")
            .contains("outcome=OK")
            .contains("params=page=2&token=***")
            .contains("body=-")
            .doesNotContain("secret-token-value")
    }

    @Test
    fun `logs POST json body with sensitive field masked on target controller logger`() {
        mockMvc.perform(
            post("/api/demo/orders")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"orderCode":"SO-100","password":"rawPassword123"}"""),
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.orderCode").value("SO-100"))

        assertThat(starterAppender.list).isEmpty()
        assertThat(controllerAppender.list).hasSize(1)

        val event = controllerAppender.list.single()
        assertThat(event.level).isEqualTo(Level.INFO)
        assertThat(event.formattedMessage)
            .contains("method=POST")
            .contains("path=/api/demo/orders")
            .contains("handler=DemoOrderController#create")
            .contains("outcome=OK")
            .contains(""""orderCode":"SO-100"""")
            .contains(""""password":"***"""")
            .doesNotContain("rawPassword123")
    }

    @Test
    fun `logs WARN with duration when controller advice handles business exception`() {
        mockMvc.perform(
            post("/api/demo/orders/business-error")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"orderCode":"SO-ERR","password":"secret"}"""),
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(4001))

        assertThat(starterAppender.list).isEmpty()
        assertThat(controllerAppender.list).hasSize(1)

        val event = controllerAppender.list.single()
        assertThat(event.loggerName).isEqualTo(DemoOrderController::class.java.name)
        assertThat(event.level).isEqualTo(Level.WARN)
        assertThat(event.formattedMessage)
            .contains("path=/api/demo/orders/business-error")
            .contains("status=200")
            .contains("durationMs=")
            .contains("requestTime=")
            .contains("outcome=ERROR")
            .contains("exception=DemoBusinessException")
            .contains("errorMsg=订单不存在")
            .contains(""""orderCode":"SO-ERR"""")
            .contains(""""password":"***"""")
            .doesNotContain("secret")
    }

    @Test
    fun `logs WARN with duration when validation exception is handled by advice`() {
        mockMvc.perform(
            post("/api/demo/orders")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"orderCode":"","password":"pwd"}"""),
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(400))

        assertThat(starterAppender.list).isEmpty()
        assertThat(controllerAppender.list).hasSize(1)

        val event = controllerAppender.list.single()
        assertThat(event.level).isEqualTo(Level.WARN)
        assertThat(event.formattedMessage)
            .contains("outcome=ERROR")
            .contains("exception=MethodArgumentNotValidException")
            .contains("durationMs=")
            .contains(""""password":"***"""")
    }

    @Test
    fun `logs ERROR with duration when controller throws unhandled exception`() {
        assertThrows<ServletException> {
            mockMvc.perform(
                post("/api/demo/orders/unhandled-error")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""{"orderCode":"SO-BOOM"}"""),
            )
        }

        assertThat(starterAppender.list).isEmpty()
        assertThat(controllerAppender.list).hasSize(1)

        val event = controllerAppender.list.single()
        assertThat(event.loggerName).isEqualTo(DemoOrderController::class.java.name)
        assertThat(event.level).isEqualTo(Level.ERROR)
        assertThat(event.formattedMessage)
            .contains("path=/api/demo/orders/unhandled-error")
            .contains("durationMs=")
            .contains("outcome=ERROR")
            .contains("exception=IllegalStateException")
            .contains("errorMsg=unexpected boom")
            .contains(""""orderCode":"SO-BOOM"""")
    }

    @Test
    fun `omits multipart upload payload and omits excluded paths`() {
        val file = MockMultipartFile("file", "demo.xlsx", "application/octet-stream", byteArrayOf(1, 2, 3))
        mockMvc.perform(multipart("/api/demo/orders/upload").file(file))
            .andExpect(status().isOk)

        assertThat(controllerAppender.list).hasSize(1)
        assertThat(controllerAppender.list.single().formattedMessage).contains("body=<multipart omitted>")

        controllerAppender.list.clear()

        mockMvc.perform(get("/actuator/health")).andExpect(status().isOk)
        mockMvc.perform(get("/actuator/prometheus")).andExpect(status().isOk)
        mockMvc.perform(get("/api/demo/skip-me")).andExpect(status().isOk)

        assertThat(controllerAppender.list).isEmpty()
        assertThat(starterAppender.list).isEmpty()
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @Import(DemoOrderController::class, DemoActuatorController::class, DemoExceptionAdvice::class)
    class TestApplication

    data class DemoCreateRequest(
        @field:NotBlank(message = "订单编码不能为空")
        val orderCode: String,
        val password: String? = null,
    )

    class DemoBusinessException(message: String) : RuntimeException(message)

    @RestController
    @RequestMapping("/api/demo")
    class DemoOrderController {

        @GetMapping("/orders")
        fun list(
            @RequestParam(required = false) page: String?,
            @RequestParam(required = false) token: String?,
        ): Map<String, String?> = mapOf("page" to page)

        @PostMapping("/orders")
        fun create(@Valid @RequestBody req: DemoCreateRequest): Map<String, String> =
            mapOf("orderCode" to req.orderCode)

        @PostMapping("/orders/business-error")
        fun businessError(@RequestBody req: DemoCreateRequest): Map<String, String> {
            throw DemoBusinessException("订单不存在")
        }

        @PostMapping("/orders/unhandled-error")
        fun unhandledError(@RequestBody req: DemoCreateRequest): Map<String, String> {
            throw IllegalStateException("unexpected boom")
        }

        @PostMapping("/orders/upload", consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
        fun upload(@RequestPart("file") file: MultipartFile): Map<String, Any> =
            mapOf("size" to file.size)

        @GetMapping("/skip-me")
        fun skipMe(): Map<String, String> = mapOf("status" to "skipped")
    }

    @RestController
    class DemoActuatorController {
        @GetMapping("/actuator/health")
        fun health(): Map<String, String> = mapOf("status" to "UP")

        @GetMapping("/actuator/prometheus")
        fun prometheus(): String = "# HELP test\n"
    }

    @RestControllerAdvice
    class DemoExceptionAdvice {
        @ExceptionHandler(DemoBusinessException::class)
        fun handleBusiness(e: DemoBusinessException): Map<String, Any> =
            mapOf("code" to 4001, "message" to (e.message ?: "error"))

        @ExceptionHandler(MethodArgumentNotValidException::class)
        fun handleValid(e: MethodArgumentNotValidException): Map<String, Any> =
            mapOf("code" to 400, "message" to (e.message ?: "invalid"))
    }
}
