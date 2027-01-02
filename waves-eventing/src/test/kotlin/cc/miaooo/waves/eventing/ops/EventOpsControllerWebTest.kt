package cc.miaooo.waves.eventing.ops

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.exception.CommonExceptionHandlingAutoConfiguration
import cc.miaooo.waves.common.security.AuthHeaders
import cc.miaooo.waves.common.security.AuthPrincipal
import cc.miaooo.waves.common.security.PrincipalType
import cc.miaooo.waves.common.security.WavesAuthProperties
import cc.miaooo.waves.common.security.WavesAuthTokenCodec
import cc.miaooo.waves.common.security.WavesServletSecurityAutoConfiguration
import cc.miaooo.waves.eventing.dlt.DeadLetterRecord
import cc.miaooo.waves.eventing.dlt.DltArchiveProperties
import cc.miaooo.waves.eventing.dlt.DltArchiveStore
import cc.miaooo.waves.eventing.dlt.DltReplayBatchResult
import cc.miaooo.waves.eventing.dlt.DltReplayService
import cc.miaooo.waves.eventing.dlt.DltStatus
import cc.miaooo.waves.eventing.outbox.OutboxProperties
import cc.miaooo.waves.eventing.outbox.OutboxRecord
import cc.miaooo.waves.eventing.outbox.OutboxRelay
import cc.miaooo.waves.eventing.outbox.OutboxStatus
import cc.miaooo.waves.eventing.outbox.OutboxStore
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.boot.autoconfigure.AutoConfigurations
import org.springframework.boot.autoconfigure.http.HttpMessageConvertersAutoConfiguration
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration
import org.springframework.boot.autoconfigure.web.servlet.WebMvcAutoConfiguration
import org.springframework.boot.test.context.runner.WebApplicationContextRunner
import org.springframework.boot.web.servlet.FilterRegistrationBean
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.DefaultMockMvcBuilder
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import java.time.Instant
import java.util.function.Supplier

class EventOpsControllerWebTest {

    private val runner = WebApplicationContextRunner()
        .withConfiguration(
            AutoConfigurations.of(
                JacksonAutoConfiguration::class.java,
                HttpMessageConvertersAutoConfiguration::class.java,
                WebMvcAutoConfiguration::class.java,
                CommonExceptionHandlingAutoConfiguration::class.java,
                WavesServletSecurityAutoConfiguration::class.java,
                EventOpsAutoConfiguration::class.java,
            ),
        )
        .withPropertyValues(
            "spring.application.name=waves-order",
            "waves.auth.enforce=true",
            "waves.auth.require-annotation-by-default=true",
            "waves.auth.permission-report.enabled=false",
        )

    @Test
    fun `EventOpsAutoConfiguration backs off without stores and activates for Outbox-only or DLT-only`() {
        runner.run { ctx ->
            assertThat(ctx).doesNotHaveBean(EventOpsController::class.java)
        }

        runner
            .withBean(OutboxStore::class.java, Supplier { mock(OutboxStore::class.java) })
            .run { ctx ->
                assertThat(ctx).hasSingleBean(EventOpsController::class.java)
            }

        runner
            .withBean(DltArchiveStore::class.java, Supplier { mock(DltArchiveStore::class.java) })
            .run { ctx ->
                assertThat(ctx).hasSingleBean(EventOpsController::class.java)
            }
    }

    @Test
    fun `ops endpoints enforce ADMIN role and serve Outbox and DLT operations`() {
        val outboxStore = mock(OutboxStore::class.java)
        val outboxRelay = mock(OutboxRelay::class.java)
        val dltStore = mock(DltArchiveStore::class.java)
        val dltReplay = mock(DltReplayService::class.java)

        val now = Instant.now()
        val secretPayload = """{"payload":{"secretConfig":{"secret":{"type":"MEDUSA","secretApiKey":"sk_live_secret_value_9999"}}}}"""
        val deadOutbox = OutboxRecord(
            id = 11L,
            eventId = "evt-outbox-11",
            topic = "SalesOrderReceivableRequested",
            eventKey = "SO-11",
            eventType = "cc.miaooo.waves.common.event.SalesOrderReceivableRequested",
            payloadJson = secretPayload,
            traceparent = null,
            status = OutboxStatus.DEAD,
            retryCount = 10,
            nextRetryAt = now,
            lastError = "Kafka timeout",
            createdAt = now,
            sentAt = null,
        )
        val retriedOutbox = deadOutbox.copy(status = OutboxStatus.PENDING, retryCount = 0, lastError = null)
        `when`(outboxStore.list(null, null, 0, 20))
            .thenReturn(PageResponse(content = listOf(deadOutbox), total = 1L, page = 0, size = 20))
        `when`(outboxStore.findById(11L)).thenReturn(deadOutbox, retriedOutbox)
        `when`(outboxStore.resetToPending(11L, now)).thenReturn(true)
        // OutboxRelay.reset uses default Instant.now(), match with any non-null helper
        `when`(outboxStore.resetToPending(org.mockito.ArgumentMatchers.eq(11L), org.mockito.ArgumentMatchers.any() ?: now))
            .thenReturn(true)

        val dltRecord = DeadLetterRecord(
            id = 21L,
            originalTopic = "PlatformOrderReceived",
            originalPartition = 0,
            originalOffset = 5L,
            dltTopic = "PlatformOrderReceived-dlt",
            consumerGroup = "waves-order",
            eventId = "evt-dlt-21",
            eventKey = "PORD-21",
            eventType = "cc.miaooo.waves.common.event.PlatformOrderReceived",
            payloadJson = secretPayload,
            traceparent = null,
            exceptionClass = "BusinessException",
            exceptionMessage = "missing sku",
            stacktrace = "trace",
            status = DltStatus.OPEN,
            replayCount = 0,
            replayedAt = null,
            resolutionNote = null,
            createdAt = now,
            updatedAt = now,
        )
        val replayedDlt = dltRecord.copy(status = DltStatus.REPLAYED, replayCount = 1, replayedAt = now)
        val ignoredDlt = dltRecord.copy(status = DltStatus.IGNORED, resolutionNote = "skip")

        `when`(dltStore.list(null, null, 0, 20))
            .thenReturn(PageResponse(content = listOf(dltRecord), total = 1L, page = 0, size = 20))
        `when`(dltStore.findById(21L)).thenReturn(dltRecord)
        `when`(dltReplay.replay(21L)).thenReturn(replayedDlt)
        `when`(dltReplay.replayBatch(listOf(21L))).thenReturn(DltReplayBatchResult(1, 1, 0, emptyList()))
        `when`(dltReplay.ignore(21L, "skip")).thenReturn(ignoredDlt)

        runner
            .withBean(OutboxStore::class.java, Supplier { outboxStore })
            .withBean(OutboxRelay::class.java, Supplier { outboxRelay })
            .withBean(DltArchiveStore::class.java, Supplier { dltStore })
            .withBean(DltReplayService::class.java, Supplier { dltReplay })
            .run { ctx ->
                val props = ctx.getBean(WavesAuthProperties::class.java)
                val authFilter = ctx.getBean("wavesAuthContextFilterRegistration", FilterRegistrationBean::class.java).filter!!
                val mockMvc: MockMvc = MockMvcBuilders.webAppContextSetup(ctx)
                    .addFilters<DefaultMockMvcBuilder>(authFilter)
                    .build()

                val operatorCtx = WavesAuthTokenCodec.sign(
                    AuthPrincipal(
                        type = PrincipalType.USER,
                        userCode = "U-OP",
                        username = "operator",
                        roles = setOf("OPERATOR"),
                        permissions = setOf("order:sales:read"),
                    ),
                    props.internalSecret,
                )
                val adminCtx = WavesAuthTokenCodec.sign(
                    AuthPrincipal(
                        type = PrincipalType.USER,
                        userCode = "U-ADMIN",
                        username = "admin",
                        roles = setOf(AuthHeaders.ROLE_ADMIN),
                        permissions = setOf(AuthHeaders.WILDCARD_PERMISSION),
                    ),
                    props.internalSecret,
                )

                // 未认证 -> 401
                mockMvc.perform(get("/api/ops/waves-order/outbox"))
                    .andExpect(status().isUnauthorized())

                // 非 ADMIN (OPERATOR) -> 403
                mockMvc.perform(
                    get("/api/ops/waves-order/dlt")
                        .header(AuthHeaders.HEADER_AUTH_CONTEXT, operatorCtx),
                ).andExpect(status().isForbidden())

                // ADMIN 查 Outbox + 重试（验证响应体已脱敏）
                val outboxListBody = mockMvc.perform(
                    get("/api/ops/waves-order/outbox")
                        .header(AuthHeaders.HEADER_AUTH_CONTEXT, adminCtx),
                )
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.content[0].id").value(11))
                    .andReturn().response.contentAsString
                assertThat(outboxListBody).doesNotContain("sk_live_secret_value_9999").contains("sk_l****9999")

                val outboxRetryBody = mockMvc.perform(
                    post("/api/ops/waves-order/outbox/11/retry")
                        .header(AuthHeaders.HEADER_AUTH_CONTEXT, adminCtx),
                )
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.status").value("PENDING"))
                    .andReturn().response.contentAsString
                assertThat(outboxRetryBody).doesNotContain("sk_live_secret_value_9999").contains("sk_l****9999")
                verify(outboxRelay).signalDispatch()

                // ADMIN 查 DLT + 重放 + 批量 + 忽略（验证响应体已脱敏）
                val dltListBody = mockMvc.perform(
                    get("/api/ops/waves-order/dlt")
                        .header(AuthHeaders.HEADER_AUTH_CONTEXT, adminCtx),
                )
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.total").value(1))
                    .andReturn().response.contentAsString
                assertThat(dltListBody).doesNotContain("sk_live_secret_value_9999").contains("sk_l****9999")

                val dltDetailBody = mockMvc.perform(
                    get("/api/ops/waves-order/dlt/21")
                        .header(AuthHeaders.HEADER_AUTH_CONTEXT, adminCtx),
                )
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.originalTopic").value("PlatformOrderReceived"))
                    .andReturn().response.contentAsString
                assertThat(dltDetailBody).doesNotContain("sk_live_secret_value_9999").contains("sk_l****9999")

                val dltReplayBody = mockMvc.perform(
                    post("/api/ops/waves-order/dlt/21/replay")
                        .header(AuthHeaders.HEADER_AUTH_CONTEXT, adminCtx),
                )
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.status").value("REPLAYED"))
                    .andReturn().response.contentAsString
                assertThat(dltReplayBody).doesNotContain("sk_live_secret_value_9999").contains("sk_l****9999")

                mockMvc.perform(
                    post("/api/ops/waves-order/dlt/replay-batch")
                        .header(AuthHeaders.HEADER_AUTH_CONTEXT, adminCtx)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""{"ids":[21]}"""),
                )
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.succeeded").value(1))

                val dltIgnoreBody = mockMvc.perform(
                    post("/api/ops/waves-order/dlt/21/ignore")
                        .header(AuthHeaders.HEADER_AUTH_CONTEXT, adminCtx)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""{"note":"skip"}"""),
                )
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.status").value("IGNORED"))
                    .andReturn().response.contentAsString
                assertThat(dltIgnoreBody).doesNotContain("sk_live_secret_value_9999").contains("sk_l****9999")
            }
    }

    @Test
    fun `metadata endpoint enforces ADMIN or INTERNAL_SERVICE and merges configured with observed topics`() {
        val outboxStore = mock(OutboxStore::class.java)
        val dltStore = mock(DltArchiveStore::class.java)
        `when`(outboxStore.findDistinctTopics()).thenReturn(listOf("SalesOrderCancelled", "ObservedOutboxTopic"))
        `when`(dltStore.findDistinctTopics()).thenReturn(listOf("PlatformOrderReceived", "ObservedDltTopic"))

        val outboxProps = OutboxProperties().apply {
            enabled = true
            topics = listOf("GoodsListingChanged", "SalesOrderCancelled", " ")
        }
        val dltProps = DltArchiveProperties().apply {
            enabled = true
            topics = listOf("PlatformOrderReceived-dlt", "CustomEvent.DLT", "")
        }

        runner
            .withPropertyValues("waves.eventing.ops.service-label=交易服务")
            .withBean(OutboxStore::class.java, Supplier { outboxStore })
            .withBean(DltArchiveStore::class.java, Supplier { dltStore })
            .withBean(OutboxProperties::class.java, Supplier { outboxProps })
            .withBean(DltArchiveProperties::class.java, Supplier { dltProps })
            .run { ctx ->
                val props = ctx.getBean(WavesAuthProperties::class.java)
                val authFilter = ctx.getBean("wavesAuthContextFilterRegistration", FilterRegistrationBean::class.java).filter!!
                val mockMvc: MockMvc = MockMvcBuilders.webAppContextSetup(ctx)
                    .addFilters<DefaultMockMvcBuilder>(authFilter)
                    .build()

                val operatorCtx = WavesAuthTokenCodec.sign(
                    AuthPrincipal(
                        type = PrincipalType.USER,
                        userCode = "U-OP",
                        username = "operator",
                        roles = setOf("OPERATOR"),
                        permissions = setOf("order:sales:read"),
                    ),
                    props.internalSecret,
                )
                val adminCtx = WavesAuthTokenCodec.sign(
                    AuthPrincipal(
                        type = PrincipalType.USER,
                        userCode = "U-ADMIN",
                        username = "admin",
                        roles = setOf(AuthHeaders.ROLE_ADMIN),
                        permissions = setOf(AuthHeaders.WILDCARD_PERMISSION),
                    ),
                    props.internalSecret,
                )
                val internalToken = WavesAuthTokenCodec.sign(
                    AuthPrincipal(
                        type = PrincipalType.INTERNAL_SERVICE,
                        serviceName = "waves-gateway",
                    ),
                    props.internalSecret,
                )

                mockMvc.perform(get("/api/ops/waves-order/metadata"))
                    .andExpect(status().isUnauthorized())

                mockMvc.perform(
                    get("/api/ops/waves-order/metadata")
                        .header(AuthHeaders.HEADER_AUTH_CONTEXT, operatorCtx),
                ).andExpect(status().isForbidden())

                mockMvc.perform(
                    get("/api/ops/waves-order/metadata")
                        .header(AuthHeaders.HEADER_AUTH_CONTEXT, adminCtx),
                )
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.code").value("waves-order"))
                    .andExpect(jsonPath("$.data.label").value("交易服务"))
                    .andExpect(jsonPath("$.data.outboxEnabled").value(true))
                    .andExpect(jsonPath("$.data.outboxTopics[0]").value("GoodsListingChanged"))
                    .andExpect(jsonPath("$.data.outboxTopics[1]").value("SalesOrderCancelled"))
                    .andExpect(jsonPath("$.data.outboxTopics[2]").value("ObservedOutboxTopic"))
                    .andExpect(jsonPath("$.data.outboxTopics.length()").value(3))
                    .andExpect(jsonPath("$.data.dltEnabled").value(true))
                    .andExpect(jsonPath("$.data.dltTopics[0]").value("PlatformOrderReceived"))
                    .andExpect(jsonPath("$.data.dltTopics[1]").value("CustomEvent"))
                    .andExpect(jsonPath("$.data.dltTopics[2]").value("ObservedDltTopic"))
                    .andExpect(jsonPath("$.data.dltTopics.length()").value(3))

                mockMvc.perform(
                    get("/api/ops/waves-order/metadata")
                        .header(AuthHeaders.HEADER_INTERNAL_TOKEN, internalToken),
                )
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.code").value("waves-order"))
                    .andExpect(jsonPath("$.data.label").value("交易服务"))
            }
    }

    @Test
    fun `metadata endpoint handles outbox-only, dlt-only, and blank serviceLabel fallback`() {
        val outboxStore = mock(OutboxStore::class.java)
        `when`(outboxStore.findDistinctTopics()).thenReturn(listOf("OnlyOutboxTopic"))

        runner
            .withBean(OutboxStore::class.java, Supplier { outboxStore })
            .run { ctx ->
                val props = ctx.getBean(WavesAuthProperties::class.java)
                val authFilter = ctx.getBean("wavesAuthContextFilterRegistration", FilterRegistrationBean::class.java).filter!!
                val mockMvc: MockMvc = MockMvcBuilders.webAppContextSetup(ctx)
                    .addFilters<DefaultMockMvcBuilder>(authFilter)
                    .build()
                val adminCtx = WavesAuthTokenCodec.sign(
                    AuthPrincipal(
                        type = PrincipalType.USER,
                        userCode = "U-ADMIN",
                        username = "admin",
                        roles = setOf(AuthHeaders.ROLE_ADMIN),
                        permissions = setOf(AuthHeaders.WILDCARD_PERMISSION),
                    ),
                    props.internalSecret,
                )

                mockMvc.perform(
                    get("/api/ops/waves-order/metadata")
                        .header(AuthHeaders.HEADER_AUTH_CONTEXT, adminCtx),
                )
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.code").value("waves-order"))
                    .andExpect(jsonPath("$.data.label").value("waves-order"))
                    .andExpect(jsonPath("$.data.outboxEnabled").value(true))
                    .andExpect(jsonPath("$.data.outboxTopics[0]").value("OnlyOutboxTopic"))
                    .andExpect(jsonPath("$.data.dltEnabled").value(false))
                    .andExpect(jsonPath("$.data.dltTopics.length()").value(0))
            }

        val dltStore = mock(DltArchiveStore::class.java)
        `when`(dltStore.findDistinctTopics()).thenReturn(listOf("OnlyDltTopic"))

        runner
            .withPropertyValues("waves.eventing.ops.service-label=统计服务")
            .withBean(DltArchiveStore::class.java, Supplier { dltStore })
            .run { ctx ->
                val props = ctx.getBean(WavesAuthProperties::class.java)
                val authFilter = ctx.getBean("wavesAuthContextFilterRegistration", FilterRegistrationBean::class.java).filter!!
                val mockMvc: MockMvc = MockMvcBuilders.webAppContextSetup(ctx)
                    .addFilters<DefaultMockMvcBuilder>(authFilter)
                    .build()
                val adminCtx = WavesAuthTokenCodec.sign(
                    AuthPrincipal(
                        type = PrincipalType.USER,
                        userCode = "U-ADMIN",
                        username = "admin",
                        roles = setOf(AuthHeaders.ROLE_ADMIN),
                        permissions = setOf(AuthHeaders.WILDCARD_PERMISSION),
                    ),
                    props.internalSecret,
                )

                mockMvc.perform(
                    get("/api/ops/waves-order/metadata")
                        .header(AuthHeaders.HEADER_AUTH_CONTEXT, adminCtx),
                )
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.label").value("统计服务"))
                    .andExpect(jsonPath("$.data.outboxEnabled").value(false))
                    .andExpect(jsonPath("$.data.outboxTopics.length()").value(0))
                    .andExpect(jsonPath("$.data.dltEnabled").value(true))
                    .andExpect(jsonPath("$.data.dltTopics[0]").value("OnlyDltTopic"))
            }
    }
}
