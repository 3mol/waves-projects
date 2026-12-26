package cc.miaooo.waves.common.event

import cc.miaooo.waves.common.enum.PublishAction
import java.time.LocalDateTime

/**
 * SPU 维度商品刊登结果回调事件（`waves-order-sync` 经 Outbox 发布，`waves-goods` 消费回填外部 ID 与日志）。
 * Topic = `GoodsPublishCompleted`，Key = `$shopCode:$spuCode`。
 */
class GoodsPublishCompleted(
    override val aggregateId: String,
    override val payload: GoodsPublishCompletedPayload,
) : DomainEvent<String, GoodsPublishCompletedPayload>()

data class PublishStepLog(
    val step: String,
    val label: String,
    val status: String,
    val durationMs: Long = 0L,
    val httpStatus: Int? = null,
    val detail: String = "",
    val rawError: String? = null,
)

data class PublishVariantResultPayload(
    val skuCode: String,
    val platformSku: String,
    val externalVariantId: String,
    val variantTitle: String = "",
)

data class GoodsPublishCompletedPayload(
    val publishRequestId: String,
    val listingId: Long,
    val spuCode: String,
    val shopCode: String,
    val action: PublishAction,
    val success: Boolean,
    val externalProductId: String? = null,
    val variantResults: List<PublishVariantResultPayload> = emptyList(),
    val errorCode: String? = null,
    val errorSummary: String? = null,
    val retryable: Boolean = false,
    val stepLogs: List<PublishStepLog> = emptyList(),
    val finishedAt: LocalDateTime = LocalDateTime.now(),
)
