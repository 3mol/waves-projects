package cc.miaooo.waves.eventing.ops

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.common.security.AuthHeaders
import cc.miaooo.waves.common.security.RequireRole
import cc.miaooo.waves.eventing.dlt.DeadLetterRecord
import cc.miaooo.waves.eventing.dlt.DltArchiveListener
import cc.miaooo.waves.eventing.dlt.DltArchiveProperties
import cc.miaooo.waves.eventing.dlt.DltArchiveStore
import cc.miaooo.waves.eventing.dlt.DltIgnoreRequest
import cc.miaooo.waves.eventing.dlt.DltReplayBatchRequest
import cc.miaooo.waves.eventing.dlt.DltReplayBatchResult
import cc.miaooo.waves.eventing.dlt.DltReplayService
import cc.miaooo.waves.eventing.dlt.DltStatus
import cc.miaooo.waves.eventing.outbox.OutboxProperties
import cc.miaooo.waves.eventing.outbox.OutboxRecord
import cc.miaooo.waves.eventing.outbox.OutboxRelay
import cc.miaooo.waves.eventing.outbox.OutboxStatus
import cc.miaooo.waves.eventing.outbox.OutboxStore
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/**
 * 统一的 Outbox 与 DLT 死信运维控制器，由 [EventOpsAutoConfiguration] 在启用 Outbox 或 DLT 归档的服务中自动注册。
 *
 * 权限策略：标注类级别 `@RequireRole("ADMIN")`，既满足全服务 `require-annotation-by-default=true` 闭环校验，
 * 又避免各微服务重复上报同编码 `BasePermission` 到 `waves-auth` 引发冲突。
 */
@RestController
@RequireRole(AuthHeaders.ROLE_ADMIN)
@RequestMapping("\${waves.eventing.ops.base-path:/api/ops/\${spring.application.name:waves-service}}")
class EventOpsController(
    private val outboxStore: OutboxStore?,
    private val outboxRelay: OutboxRelay?,
    private val dltArchiveStore: DltArchiveStore?,
    private val dltReplayService: DltReplayService?,
    private val serviceCode: String,
    private val opsProperties: EventOpsProperties,
    private val outboxProperties: OutboxProperties?,
    private val dltArchiveProperties: DltArchiveProperties?,
) {

    @GetMapping("/metadata")
    fun metadata(): ResponseDto<EventOpsServiceMetadata> {
        val code = serviceCode.trim().ifBlank { "waves-service" }
        val label = opsProperties.serviceLabel.trim().ifBlank { code }
        val currentOutboxStore = outboxStore
        val outboxEnabled = currentOutboxStore != null
        val outboxTopics = if (currentOutboxStore == null) {
            emptyList()
        } else {
            val configured = outboxProperties?.topics.orEmpty()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            val observed = runCatching { currentOutboxStore.findDistinctTopics() }
                .getOrDefault(emptyList())
                .orEmpty()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            (configured + observed).distinct()
        }
        val currentDltStore = dltArchiveStore
        val dltEnabled = currentDltStore != null
        val dltTopics = if (currentDltStore == null) {
            emptyList()
        } else {
            val configured = dltArchiveProperties?.topics.orEmpty()
                .map { DltArchiveListener.stripDltSuffix(it.trim()) }
                .filter { it.isNotEmpty() }
            val observed = runCatching { currentDltStore.findDistinctTopics() }
                .getOrDefault(emptyList())
                .orEmpty()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            (configured + observed).distinct()
        }
        return ResponseDto.success(
            EventOpsServiceMetadata(
                code = code,
                label = label,
                outboxEnabled = outboxEnabled,
                outboxTopics = outboxTopics,
                dltEnabled = dltEnabled,
                dltTopics = dltTopics,
            ),
        )
    }

    @GetMapping("/outbox")
    fun listOutbox(
        @RequestParam(required = false) status: OutboxStatus?,
        @RequestParam(required = false) topic: String?,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
    ): ResponseDto<PageResponse<OutboxRecord>> {
        val result = requireOutboxStore().list(status, topic, page, size)
        return ResponseDto.success(result.copy(content = result.content.map(::redact)))
    }

    @PostMapping("/outbox/{id}/retry")
    fun retryOutbox(@PathVariable id: Long): ResponseDto<OutboxRecord> {
        val store = requireOutboxStore()
        val existing = store.findById(id)
            ?: throw BusinessException(404, "Outbox 记录不存在: $id")
        if (!store.resetToPending(id)) {
            throw BusinessException(400, "仅 DEAD 状态 Outbox 记录允许人工重试，当前状态: ${existing.status}")
        }
        outboxRelay?.signalDispatch()
        return ResponseDto.success(redact(store.findById(id) ?: existing))
    }

    @GetMapping("/dlt")
    fun listDlt(
        @RequestParam(required = false) status: DltStatus?,
        @RequestParam(required = false) topic: String?,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
    ): ResponseDto<PageResponse<DeadLetterRecord>> {
        val result = requireDltStore().list(status, topic, page, size)
        return ResponseDto.success(result.copy(content = result.content.map(::redact)))
    }

    @GetMapping("/dlt/{id}")
    fun getDlt(@PathVariable id: Long): ResponseDto<DeadLetterRecord> {
        val record = requireDltStore().findById(id)
            ?: throw BusinessException(404, "死信记录不存在: $id")
        return ResponseDto.success(redact(record))
    }

    @PostMapping("/dlt/{id}/replay")
    fun replayDlt(@PathVariable id: Long): ResponseDto<DeadLetterRecord> =
        ResponseDto.success(redact(requireDltReplayService().replay(id)))

    @PostMapping("/dlt/replay-batch")
    fun replayDltBatch(@RequestBody request: DltReplayBatchRequest): ResponseDto<DltReplayBatchResult> =
        ResponseDto.success(requireDltReplayService().replayBatch(request.ids))

    @PostMapping("/dlt/{id}/ignore")
    fun ignoreDlt(
        @PathVariable id: Long,
        @RequestBody(required = false) request: DltIgnoreRequest?,
    ): ResponseDto<DeadLetterRecord> =
        ResponseDto.success(redact(requireDltReplayService().ignore(id, request?.note)))

    private fun redact(record: OutboxRecord): OutboxRecord =
        record.copy(payloadJson = EventPayloadRedactor.redact(record.payloadJson))

    private fun redact(record: DeadLetterRecord): DeadLetterRecord =
        record.copy(payloadJson = EventPayloadRedactor.redact(record.payloadJson))

    private fun requireOutboxStore(): OutboxStore =
        outboxStore ?: throw BusinessException(404, "当前服务未启用 Outbox")

    private fun requireDltStore(): DltArchiveStore =
        dltArchiveStore ?: throw BusinessException(404, "当前服务未启用 DLT 死信归档")

    private fun requireDltReplayService(): DltReplayService =
        dltReplayService ?: throw BusinessException(404, "当前服务未启用 DLT 死信重放")
}
