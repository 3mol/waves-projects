package cc.miaooo.waves.common.event

import cc.miaooo.waves.common.enum.ChannelRecalcTriggerReason
import cc.miaooo.waves.common.enum.GoodsListingChangeType
import cc.miaooo.waves.common.enum.InventoryReportStatus
import cc.miaooo.waves.common.enum.InventoryTxType
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.enum.SalesStatus
import cc.miaooo.waves.common.enum.SellableStockSource
import com.fasterxml.jackson.databind.SerializationFeature
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.LocalDateTime

class ChannelInventoryEventTest {

    private val mapper = jacksonObjectMapper()
        .findAndRegisterModules()
        .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)

    @Test
    fun `PlatformOrderPayload defaults shopCode to WAVESSHOP when omitted in legacy json`() {
        val legacyJson = """
            {
              "salesOrderCode": "SO-LEGACY-1",
              "platformOrderNo": "EXT-1",
              "salesPlatform": "INDEPENDENT",
              "items": [{"platformSku": "PS-1", "quantity": 2, "unitPrice": 12.50}],
              "placedAt": "2026-12-07T10:00:00"
            }
        """.trimIndent()

        val payload = mapper.readValue(legacyJson, PlatformOrderPayload::class.java)
        assertThat(payload.shopCode).isEqualTo("WAVESSHOP")

        val explicit = PlatformOrderPayload(
            salesOrderCode = "SO-2",
            platformOrderNo = "EXT-2",
            salesPlatform = SalesPlatform.AMAZON,
            items = listOf(PlatformOrderItemPayload("PS-2", 1, BigDecimal("99.00"))),
            placedAt = LocalDateTime.of(2026, 12, 7, 10, 0, 0),
            shopCode = "AMZ-US-1",
        )
        val roundTripped = mapper.readValue(mapper.writeValueAsString(explicit), PlatformOrderPayload::class.java)
        assertThat(roundTripped).isEqualTo(explicit)
    }

    @Test
    fun `InventoryAvailableChanged, GoodsListingChanged, and SellableInventoryReportRequested round-trip cleanly`() {
        val invEvent = InventoryAvailableChanged(
            aggregateId = "SKU-1",
            payload = InventoryAvailableChangedPayload(
                warehouseCode = "WH-1",
                skuCode = "SKU-1",
                txType = InventoryTxType.PURCHASE_INBOUND,
                availableBefore = 10,
                availableAfter = 25,
                referenceCode = "IB-1",
                referenceType = "INBOUND_ORDER",
            ),
        )
        val invJson = mapper.readTree(mapper.writeValueAsString(invEvent))
        assertThat(invJson["aggregateId"].asText()).isEqualTo("SKU-1")
        assertThat(invJson["payload"]["availableAfter"].asInt()).isEqualTo(25)

        val goodsEvent = GoodsListingChanged(
            aggregateId = "SKU-1",
            payload = GoodsListingChangedPayload(
                goodsId = 42L,
                shopCode = "AMZ-US-1",
                platformSku = "PS-AMZ-1",
                salesPlatform = "AMAZON",
                salesStatus = SalesStatus.ON_SALE,
                relatedSkuCode = "SKU-1",
                previousRelatedSkuCode = "SKU-OLD",
                changeType = GoodsListingChangeType.SKU_LINKED,
            ),
        )
        val goodsJson = mapper.readTree(mapper.writeValueAsString(goodsEvent))
        assertThat(goodsJson["payload"]["shopCode"].asText()).isEqualTo("AMZ-US-1")
        assertThat(goodsJson["payload"]["previousRelatedSkuCode"].asText()).isEqualTo("SKU-OLD")
        assertThat(goodsJson["payload"]["changeType"].asText()).isEqualTo("SKU_LINKED")

        val reportEvent = SellableInventoryReportRequested(
            aggregateId = "AMZ-US-1:PS-AMZ-1",
            payload = SellableInventoryReportRequestedPayload(
                reportRequestId = "REQ-1",
                shopCode = "AMZ-US-1",
                platformSku = "PS-AMZ-1",
                skuCode = "SKU-1",
                salesPlatform = SalesPlatform.AMAZON,
                sellableQty = 18,
                reportVersion = 3L,
                forceReport = true,
                sellableSource = SellableStockSource.LOGICAL,
                baseQty = 20,
                safetyStock = 2,
                triggerReason = ChannelRecalcTriggerReason.MANUAL_RECONCILE,
            ),
        )
        val reportJson = mapper.readTree(mapper.writeValueAsString(reportEvent))
        assertThat(reportJson["aggregateId"].asText()).isEqualTo("AMZ-US-1:PS-AMZ-1")
        assertThat(reportJson["payload"]["reportVersion"].asLong()).isEqualTo(3L)
        assertThat(reportJson["payload"]["forceReport"].asBoolean()).isTrue()
        assertThat(InventoryReportStatus.entries).containsExactly(
            InventoryReportStatus.SUCCESS,
            InventoryReportStatus.FAILED,
            InventoryReportStatus.SKIPPED_STALE,
            InventoryReportStatus.SKIPPED_UNSUPPORTED,
        )
    }
}
