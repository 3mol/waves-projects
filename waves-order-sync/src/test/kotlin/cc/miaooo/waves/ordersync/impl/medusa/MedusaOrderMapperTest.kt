package cc.miaooo.waves.ordersync.impl.medusa

import cc.miaooo.waves.common.enum.SalesPlatform
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset

@Tag("order-sync")
class MedusaOrderMapperTest {

    private val fixedInstant = Instant.parse("2026-12-26T04:00:00Z")
    private val mapper = MedusaOrderMapper(Clock.fixed(fixedInstant, ZoneOffset.UTC))

    private fun defaultProps() = MedusaSyncProperties().apply {
        shopCode = " medusa "
        codePrefix = "MEDUSA-"
        allowedPaymentStatuses = listOf("authorized", "captured", "partially_captured")
    }

    @Test
    fun `maps valid medusa order to normalized PlatformOrder with scale-2 price`() {
        val dto = MedusaOrderDto(
            id = "order_123",
            displayId = 7L,
            status = "pending",
            paymentStatus = "Captured",
            currencyCode = "eur",
            createdAt = "2026-12-26T03:16:23.626Z",
            items = listOf(
                MedusaOrderItemDto(id = "i1", variantSku = " SWEATSHIRT-S ", quantity = 2, unitPrice = BigDecimal("10.556")),
            ),
        )

        val result = mapper.toPlatformOrder(dto, defaultProps())

        assertThat(result).isNotNull
        assertThat(result!!.salesOrderCode).isEqualTo("MEDUSA-order_123")
        assertThat(result.platformOrderNo).isEqualTo("order_123")
        assertThat(result.salesPlatform).isEqualTo(SalesPlatform.INDEPENDENT)
        assertThat(result.shopCode).isEqualTo("MEDUSA")
        assertThat(result.placedAt).isEqualTo(LocalDateTime.of(2026, 12, 26, 3, 16, 23, 626_000_000))
        assertThat(result.items).hasSize(1)
        assertThat(result.items.first().platformSku).isEqualTo("SWEATSHIRT-S")
        assertThat(result.items.first().quantity).isEqualTo(2)
        assertThat(result.items.first().unitPrice).isEqualTo(BigDecimal("10.56"))
    }

    @Test
    fun `skips blank id and canceled orders`() {
        val props = defaultProps()
        assertThat(mapper.toPlatformOrder(MedusaOrderDto(id = " "), props)).isNull()
        assertThat(
            mapper.toPlatformOrder(
                MedusaOrderDto(
                    id = "order_c",
                    status = "CANCELED",
                    paymentStatus = "captured",
                    items = listOf(MedusaOrderItemDto(variantSku = "SKU-1", quantity = 1, unitPrice = BigDecimal.TEN)),
                ),
                props,
            ),
        ).isNull()
    }

    @Test
    fun `filters by allowedPaymentStatuses when configured`() {
        val props = defaultProps()
        val unpaid = MedusaOrderDto(
            id = "order_u",
            status = "pending",
            paymentStatus = "not_paid",
            items = listOf(MedusaOrderItemDto(variantSku = "SKU-1", quantity = 1, unitPrice = BigDecimal.TEN)),
        )
        assertThat(mapper.toPlatformOrder(unpaid, props)).isNull()

        val unrestricted = defaultProps().apply { allowedPaymentStatuses = emptyList() }
        assertThat(mapper.toPlatformOrder(unpaid, unrestricted)).isNotNull
    }

    @Test
    fun `filters invalid items and skips order when no valid items remain`() {
        val props = defaultProps()
        val dto = MedusaOrderDto(
            id = "order_bad_items",
            status = "pending",
            paymentStatus = "authorized",
            items = listOf(
                MedusaOrderItemDto(variantSku = "  ", quantity = 1, unitPrice = BigDecimal.TEN),
                MedusaOrderItemDto(variantSku = "SKU-ZERO-QTY", quantity = 0, unitPrice = BigDecimal.TEN),
                MedusaOrderItemDto(variantSku = "SKU-NULL-PRICE", quantity = 1, unitPrice = null),
                MedusaOrderItemDto(variantSku = "SKU-NEG-PRICE", quantity = 1, unitPrice = BigDecimal("-1.00")),
            ),
        )
        assertThat(mapper.toPlatformOrder(dto, props)).isNull()
    }

    @Test
    fun `falls back to clock now when createdAt is missing or invalid`() {
        val props = defaultProps()
        val invalidTs = MedusaOrderDto(
            id = "order_ts",
            status = "pending",
            paymentStatus = "captured",
            createdAt = "not-a-timestamp",
            items = listOf(MedusaOrderItemDto(variantSku = "SKU-1", quantity = 1, unitPrice = BigDecimal("5"))),
        )
        val nullTs = invalidTs.copy(createdAt = null)

        assertThat(mapper.toPlatformOrder(invalidTs, props)!!.placedAt)
            .isEqualTo(LocalDateTime.ofInstant(fixedInstant, ZoneOffset.UTC))
        assertThat(mapper.toPlatformOrder(nullTs, props)!!.placedAt)
            .isEqualTo(LocalDateTime.ofInstant(fixedInstant, ZoneOffset.UTC))
    }
}
