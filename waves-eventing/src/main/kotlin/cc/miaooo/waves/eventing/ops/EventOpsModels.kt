package cc.miaooo.waves.eventing.ops

data class EventOpsServiceMetadata(
    val code: String,
    val label: String,
    val outboxEnabled: Boolean,
    val outboxTopics: List<String>,
    val dltEnabled: Boolean,
    val dltTopics: List<String>,
)
