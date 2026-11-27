package cc.miaooo.waves.settlement.consumer

import cc.miaooo.waves.common.enum.CounterpartyType
import cc.miaooo.waves.common.enum.SettlementDirection
import cc.miaooo.waves.common.enum.SettlementSourceType
import cc.miaooo.waves.common.event.PurchaseInboundSettlementRequested
import cc.miaooo.waves.common.event.PurchaseReturnSettlementRequested
import cc.miaooo.waves.common.event.SalesOrderReceivableRequested
import cc.miaooo.waves.common.event.SettlementItemPayload
import cc.miaooo.waves.common.event.ShipmentFreightSettlementRequested
import cc.miaooo.waves.settlement.service.SettlementItemService
import org.assertj.core.api.Assertions.assertThat
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.kafka.test.context.EmbeddedKafka
import org.springframework.test.context.TestPropertySource
import java.math.BigDecimal
import java.time.Duration

@SpringBootTest
@EmbeddedKafka(
    partitions = 1,
    topics = [
        "PurchaseInboundSettlementRequested",
        "PurchaseReturnSettlementRequested",
        "ShipmentFreightSettlementRequested",
        "SalesOrderReceivableRequested",
    ],
    bootstrapServersProperty = "spring.kafka.bootstrap-servers",
)
@TestPropertySource(properties = [
    "spring.kafka.producer.key-serializer=org.apache.kafka.common.serialization.StringSerializer",
    "spring.kafka.producer.value-serializer=org.springframework.kafka.support.serializer.JsonSerializer",
    "waves.auth.permission-report.enabled=false",
])
@Tag("integration")
class SettlementEventConsumerTest {

    @Autowired
    private lateinit var kafkaTemplate: KafkaTemplate<String, Any>

    @Autowired
    private lateinit var settlementItemService: SettlementItemService

    @Test
    fun `purchase inbound event creates payable item`() {
        val sourceCode = "IB-TEST-${System.nanoTime()}"
        val payload = payload(
            sourceCode = sourceCode,
            direction = SettlementDirection.PAYABLE,
            counterpartyType = CounterpartyType.SUPPLIER,
            counterpartyCode = "SUP-1",
            sourceType = SettlementSourceType.PURCHASE_INBOUND,
            amount = BigDecimal("1000"),
        )
        kafkaTemplate.send(
            "PurchaseInboundSettlementRequested",
            sourceCode,
            PurchaseInboundSettlementRequested(sourceCode, payload),
        ).get()

        val item = awaitItem(SettlementSourceType.PURCHASE_INBOUND, sourceCode)
        assertThat(item.direction).isEqualTo(SettlementDirection.PAYABLE)
        assertThat(item.counterpartyType).isEqualTo(CounterpartyType.SUPPLIER)
        assertThat(item.amount).isEqualByComparingTo("1000")
    }

    @Test
    fun `purchase return event creates negative payable item`() {
        val sourceCode = "PR-TEST-${System.nanoTime()}"
        val payload = payload(
            sourceCode = sourceCode,
            direction = SettlementDirection.PAYABLE,
            counterpartyType = CounterpartyType.SUPPLIER,
            counterpartyCode = "SUP-2",
            sourceType = SettlementSourceType.PURCHASE_RETURN,
            amount = BigDecimal("-300"),
        )
        kafkaTemplate.send(
            "PurchaseReturnSettlementRequested",
            sourceCode,
            PurchaseReturnSettlementRequested(sourceCode, payload),
        ).get()

        val item = awaitItem(SettlementSourceType.PURCHASE_RETURN, sourceCode)
        assertThat(item.amount).isEqualByComparingTo("-300")
    }

    @Test
    fun `shipment freight event creates logistics payable item`() {
        val sourceCode = "SHP-TEST-${System.nanoTime()}"
        val payload = payload(
            sourceCode = sourceCode,
            direction = SettlementDirection.PAYABLE,
            counterpartyType = CounterpartyType.LOGISTICS,
            counterpartyCode = "CH-DHL",
            sourceType = SettlementSourceType.SHIPMENT_FREIGHT,
            amount = BigDecimal("130"),
            quantity = BigDecimal("1.2"),
        )
        kafkaTemplate.send(
            "ShipmentFreightSettlementRequested",
            sourceCode,
            ShipmentFreightSettlementRequested(sourceCode, payload),
        ).get()

        val item = awaitItem(SettlementSourceType.SHIPMENT_FREIGHT, sourceCode)
        assertThat(item.counterpartyType).isEqualTo(CounterpartyType.LOGISTICS)
        assertThat(item.amount).isEqualByComparingTo("130")
    }

    @Test
    fun `sales order event creates receivable item`() {
        val sourceCode = "SO-TEST-${System.nanoTime()}"
        val payload = payload(
            sourceCode = sourceCode,
            direction = SettlementDirection.RECEIVABLE,
            counterpartyType = CounterpartyType.CUSTOMER,
            counterpartyCode = "PO-12345",
            sourceType = SettlementSourceType.SALES_ORDER,
            amount = BigDecimal("250"),
        )
        kafkaTemplate.send(
            "SalesOrderReceivableRequested",
            sourceCode,
            SalesOrderReceivableRequested(sourceCode, payload),
        ).get()

        val item = awaitItem(SettlementSourceType.SALES_ORDER, sourceCode)
        assertThat(item.direction).isEqualTo(SettlementDirection.RECEIVABLE)
        assertThat(item.counterpartyType).isEqualTo(CounterpartyType.CUSTOMER)
        assertThat(item.amount).isEqualByComparingTo("250")
    }

    @Test
    fun `redelivery produces single item (idempotency)`() {
        val sourceCode = "IB-IDEMP-${System.nanoTime()}"
        val payload = payload(
            sourceCode = sourceCode,
            direction = SettlementDirection.PAYABLE,
            counterpartyType = CounterpartyType.SUPPLIER,
            counterpartyCode = "SUP-IDEMP",
            sourceType = SettlementSourceType.PURCHASE_INBOUND,
            amount = BigDecimal("500"),
        )
        val event = PurchaseInboundSettlementRequested(sourceCode, payload)
        kafkaTemplate.send("PurchaseInboundSettlementRequested", sourceCode, event).get()
        kafkaTemplate.send("PurchaseInboundSettlementRequested", sourceCode, event).get()

        await().atMost(Duration.ofSeconds(10)).untilAsserted {
            assertThat(
                settlementItemService.findBySource(
                    SettlementSourceType.PURCHASE_INBOUND,
                    sourceCode,
                ),
            ).isNotNull()
        }
        // Second delivery must not create a duplicate
        val items = settlementItemService.list()
        val matching = items.filter { it.sourceCode == sourceCode }
        assertThat(matching).hasSize(1)
    }

    private fun payload(
        sourceCode: String,
        direction: SettlementDirection,
        counterpartyType: CounterpartyType,
        counterpartyCode: String,
        sourceType: SettlementSourceType,
        amount: BigDecimal,
        quantity: BigDecimal? = null,
    ) = SettlementItemPayload(
        itemCode = "SI-$sourceCode",
        direction = direction,
        counterpartyType = counterpartyType,
        counterpartyCode = counterpartyCode,
        sourceType = sourceType,
        sourceCode = sourceCode,
        amount = amount,
        quantity = quantity,
        remark = "test",
    )

    private fun awaitItem(
        sourceType: SettlementSourceType,
        sourceCode: String,
    ) = run {
        await()
            .atMost(Duration.ofSeconds(15))
            .pollInterval(Duration.ofMillis(500))
            .untilAsserted {
                assertThat(settlementItemService.findBySource(sourceType, sourceCode)).isNotNull()
            }
        settlementItemService.toResponse(
            settlementItemService.findBySource(sourceType, sourceCode)!!,
        )
    }
}
