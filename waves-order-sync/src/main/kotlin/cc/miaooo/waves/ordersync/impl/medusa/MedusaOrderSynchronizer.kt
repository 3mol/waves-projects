package cc.miaooo.waves.ordersync.impl.medusa

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.ordersync.OrderSynchronizer
import cc.miaooo.waves.ordersync.PlatformOrder
import cc.miaooo.waves.ordersync.cursor.entity.OrderSyncCursor
import cc.miaooo.waves.ordersync.cursor.repository.OrderSyncCursorRepository
import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Component
import java.time.Instant
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference

@Component
@ConditionalOnProperty(name = ["waves.sync.medusa.enabled"], havingValue = "true")
class MedusaOrderSynchronizer(
    private val props: MedusaSyncProperties,
    private val client: MedusaAdminClient,
    private val mapper: MedusaOrderMapper,
    private val cursorRepository: OrderSyncCursorRepository,
) : OrderSynchronizer {

    private val log = LoggerFactory.getLogger(javaClass)

    private data class PendingCursor(val createdAt: Instant, val orderId: String)

    private val pendingCursor = AtomicReference<PendingCursor?>(null)
    private val recentlyPublishedIds = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())

    override val platform: SalesPlatform = SalesPlatform.INDEPENDENT
    override val intervalMs: Long get() = props.intervalMs
    override val initialDelayMs: Long get() = props.initialDelayMs

    private val normalizedShopCode: String get() = props.shopCode.trim().uppercase()
    private val adapterKey: String get() = "MEDUSA:$normalizedShopCode"

    override fun pull(): List<PlatformOrder> {
        if (props.apiKey.isBlank()) {
            log.warn("medusa sync enabled but apiKey is blank — skipping tick")
            return emptyList()
        }

        val cursor = cursorRepository.findByAdapterKey(adapterKey)
        val cursorInstant = mapper.parseInstant(cursor?.cursorTimestamp)
        val querySince = cursorInstant?.minusSeconds(props.lookbackSeconds.coerceAtLeast(0L))
        val pageSize = props.pageSize.coerceAtLeast(1)
        val maxPages = props.maxPagesPerTick.coerceAtLeast(1)

        val fetchedById = LinkedHashMap<String, MedusaOrderDto>()
        for (pageIdx in 0 until maxPages) {
            val offset = pageIdx * pageSize
            val resp = try {
                client.listOrders(querySince, pageSize, offset)
            } catch (ex: Exception) {
                log.warn("fetch medusa orders failed (offset={}, since={}): {}", offset, querySince, ex.message)
                return emptyList()
            }
            for (dto in resp.orders) {
                if (dto.id.isNotBlank()) {
                    fetchedById.putIfAbsent(dto.id, dto)
                }
            }
            if (resp.orders.size < pageSize) {
                break
            }
        }

        if (fetchedById.isEmpty()) {
            return emptyList()
        }

        val mappedOrders = mutableListOf<PlatformOrder>()
        var maxCursor: PendingCursor? = null

        for (dto in fetchedById.values) {
            if (dto.id in recentlyPublishedIds || (cursor != null && dto.id == cursor.lastOrderId)) {
                continue
            }
            val mapped = mapper.toPlatformOrder(dto, props) ?: continue
            mappedOrders.add(mapped)

            val createdInstant = mapper.parseInstant(dto.createdAt)
            if (createdInstant != null) {
                val current = maxCursor
                if (current == null || createdInstant > current.createdAt || (createdInstant == current.createdAt && dto.id > current.orderId)) {
                    maxCursor = PendingCursor(createdInstant, dto.id)
                }
            }
        }

        if (mappedOrders.isEmpty()) {
            pendingCursor.set(null)
            return emptyList()
        }

        pendingCursor.set(maxCursor)
        return mappedOrders
    }

    override fun onBatchPublished(orders: List<PlatformOrder>) {
        if (orders.isEmpty()) {
            return
        }
        if (recentlyPublishedIds.size > MAX_RECENT_IDS) {
            recentlyPublishedIds.clear()
        }
        orders.forEach { recentlyPublishedIds.add(it.platformOrderNo) }

        val candidate = pendingCursor.getAndSet(null) ?: return
        val entity = cursorRepository.findByAdapterKey(adapterKey) ?: OrderSyncCursor().apply {
            this.adapterKey = this@MedusaOrderSynchronizer.adapterKey
            this.salesPlatform = platform
            this.shopCode = normalizedShopCode
        }

        val existingInstant = mapper.parseInstant(entity.cursorTimestamp)
        if (existingInstant == null || !candidate.createdAt.isBefore(existingInstant)) {
            entity.cursorTimestamp = candidate.createdAt.toString()
            entity.lastOrderId = candidate.orderId
            cursorRepository.save(entity)
        }
    }

    companion object {
        private const val MAX_RECENT_IDS = 1000
    }
}
