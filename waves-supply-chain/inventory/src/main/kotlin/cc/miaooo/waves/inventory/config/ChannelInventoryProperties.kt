package cc.miaooo.waves.inventory.config

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "waves.inventory.channel")
data class ChannelInventoryProperties(
    var debounceMs: Long = 2000L,
    var maxWaitMs: Long = 10000L,
    var workerPollMs: Long = 500L,
    var workerBatchSize: Int = 50,
    var workerEnabled: Boolean = true,
    var activeShopCacheTtlMs: Long = 30000L,
    var zeroOnOffSale: Boolean = false,
    var reconcile: ReconcileProperties = ReconcileProperties(),
) {
    data class ReconcileProperties(
        var enabled: Boolean = true,
        var intervalMs: Long = 1800000L,
        var lockTtlMs: Long = 60_000L,
        var lockMaxHoldMs: Long = 1_800_000L,
        var cadenceRatio: Double = 0.8,
    )
}
