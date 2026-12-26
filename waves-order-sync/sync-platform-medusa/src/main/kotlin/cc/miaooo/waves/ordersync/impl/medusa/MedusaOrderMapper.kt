package cc.miaooo.waves.ordersync.impl.medusa

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.ordersync.PlatformOrder
import cc.miaooo.waves.ordersync.PlatformOrderItem
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime

@Component
class MedusaOrderMapper(
    private val clock: Clock = Clock.systemDefaultZone(),
) {

    private val log = LoggerFactory.getLogger(javaClass)

    fun toPlatformOrder(dto: MedusaOrderDto, props: MedusaSyncProperties): PlatformOrder? {
        if (dto.id.isBlank()) {
            return null
        }
        if (dto.status.equals("canceled", ignoreCase = true)) {
            log.debug("skip canceled medusa order: id={}", dto.id)
            return null
        }
        val allowed = props.allowedPaymentStatuses
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .toSet()
        if (allowed.isNotEmpty()) {
            val paymentStatus = dto.paymentStatus?.trim()?.lowercase().orEmpty()
            if (paymentStatus !in allowed) {
                log.debug(
                    "skip medusa order with disallowed payment status: id={}, paymentStatus={}",
                    dto.id, dto.paymentStatus,
                )
                return null
            }
        }

        val items = dto.items.mapNotNull { item ->
            val sku = item.variantSku?.trim().orEmpty()
            val price = item.unitPrice
            if (sku.isEmpty() || item.quantity <= 0 || price == null || price < BigDecimal.ZERO) {
                null
            } else {
                PlatformOrderItem(
                    platformSku = sku,
                    quantity = item.quantity,
                    unitPrice = price.setScale(2, RoundingMode.HALF_UP),
                )
            }
        }
        if (items.isEmpty()) {
            log.warn("skip medusa order without valid sku items: id={}", dto.id)
            return null
        }

        val placedAt = parseInstant(dto.createdAt)
            ?.let { LocalDateTime.ofInstant(it, clock.zone) }
            ?: LocalDateTime.now(clock)

        return PlatformOrder(
            salesOrderCode = "${props.codePrefix}${dto.id}",
            platformOrderNo = dto.id,
            salesPlatform = SalesPlatform.INDEPENDENT,
            shopCode = props.shopCode.trim().uppercase(),
            items = items,
            placedAt = placedAt,
        )
    }

    fun parseInstant(raw: String?): Instant? =
        raw?.trim()?.takeIf { it.isNotEmpty() }?.let { runCatching { Instant.parse(it) }.getOrNull() }
}
