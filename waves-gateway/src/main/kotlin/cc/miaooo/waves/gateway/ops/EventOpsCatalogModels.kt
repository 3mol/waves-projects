package cc.miaooo.waves.gateway.ops

data class EventOpsServiceEntry(
    val code: String,
    val label: String,
    val topics: List<String>,
)

data class EventOpsCatalog(
    val dltServices: List<EventOpsServiceEntry>,
    val outboxServices: List<EventOpsServiceEntry>,
)

internal data class DownstreamEventOpsMetadata(
    val code: String = "",
    val label: String = "",
    val outboxEnabled: Boolean = false,
    val outboxTopics: List<String> = emptyList(),
    val dltEnabled: Boolean = false,
    val dltTopics: List<String> = emptyList(),
)
