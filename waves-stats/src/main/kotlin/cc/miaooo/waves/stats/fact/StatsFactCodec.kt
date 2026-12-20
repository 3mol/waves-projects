package cc.miaooo.waves.stats.fact

import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.stats.entity.StatsFactJournal
import com.fasterxml.jackson.databind.ObjectMapper
import org.springframework.stereotype.Component

/**
 * 标准统计事实与 `stats_fact_journal` 持久化行之间的双向编解码器。
 */
@Component
class StatsFactCodec(
    private val objectMapper: ObjectMapper,
) {
    fun toJournal(fact: StatsFactEvent): StatsFactJournal {
        val payloadJson = try {
            objectMapper.writeValueAsString(fact)
        } catch (ex: Exception) {
            throw BusinessException(
                BusinessException.STATS_FACT_TRANSLATION_FAILED,
                "序列化统计事实失败 eventId=${fact.eventId}, factType=${fact.factType}: ${ex.message}",
            )
        }
        return StatsFactJournal().apply {
            eventId = fact.eventId
            factSeq = fact.factSeq
            factType = fact.factType
            schemaVersion = fact.schemaVersion
            sourceTopic = fact.sourceTopic
            aggregateId = fact.aggregateId
            statDate = fact.statDate
            occurredAt = fact.occurredAt
            factPayloadJson = payloadJson
        }
    }

    fun fromJournal(journal: StatsFactJournal): StatsFactEvent {
        val targetClass: Class<out StatsFactEvent> = when (journal.factType) {
            SalesOrderFact.FACT_TYPE -> SalesOrderFact::class.java
            RevenueRecognizedFact.FACT_TYPE -> RevenueRecognizedFact::class.java
            CostMovementFact.FACT_TYPE -> CostMovementFact::class.java
            ProcurementFact.FACT_TYPE -> ProcurementFact::class.java
            FreightExpenseFact.FACT_TYPE -> FreightExpenseFact::class.java
            FulfillmentMilestoneFact.FACT_TYPE -> FulfillmentMilestoneFact::class.java
            else -> throw BusinessException(
                BusinessException.STATS_FACT_TRANSLATION_FAILED,
                "未知统计事实类型: ${journal.factType} (eventId=${journal.eventId}, factSeq=${journal.factSeq})",
            )
        }
        return try {
            objectMapper.readValue(journal.factPayloadJson, targetClass)
        } catch (ex: Exception) {
            throw BusinessException(
                BusinessException.STATS_FACT_TRANSLATION_FAILED,
                "反序列化统计事实失败 eventId=${journal.eventId}, factType=${journal.factType}: ${ex.message}",
            )
        }
    }
}
