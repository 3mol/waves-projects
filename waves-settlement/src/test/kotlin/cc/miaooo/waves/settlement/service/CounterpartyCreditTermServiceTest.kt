package cc.miaooo.waves.settlement.service

import cc.miaooo.waves.common.enum.CounterpartyType
import cc.miaooo.waves.common.enum.CreditTermType
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.settlement.dto.UpdateCreditTermRequest
import cc.miaooo.waves.settlement.dto.UpsertCreditTermRequest
import cc.miaooo.waves.settlement.repository.InMemoryCounterpartyCreditTermRepository
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.math.BigDecimal

class CounterpartyCreditTermServiceTest {

    @Test
    fun `CRUD works with duplicate 3013, missing 3012, and parameter validation`() {
        val service = CounterpartyCreditTermService(InMemoryCounterpartyCreditTermRepository())
        val created = service.create(
            UpsertCreditTermRequest(
                termCode = "CT-1",
                counterpartyType = CounterpartyType.SUPPLIER,
                counterpartyCode = "SUP-1",
                termType = CreditTermType.NET_DAYS,
                netDays = 45,
                defaultCurrency = "usd",
                creditLimitBase = BigDecimal("50000.00"),
            ),
        )
        assertThat(created.defaultCurrency).isEqualTo("USD")
        assertThat(service.getByCode("CT-1").netDays).isEqualTo(45)
        assertThat(service.list(CounterpartyType.SUPPLIER, "SUP-1", 1, 0, 10).total).isEqualTo(1L)

        val dupCode = assertThrows(BusinessException::class.java) {
            service.create(
                UpsertCreditTermRequest("CT-1", CounterpartyType.CUSTOMER, "C-1", CreditTermType.PREPAID),
            )
        }
        assertThat(dupCode.code).isEqualTo(BusinessException.CREDIT_TERM_DUPLICATE)

        val dupCp = assertThrows(BusinessException::class.java) {
            service.create(
                UpsertCreditTermRequest("CT-2", CounterpartyType.SUPPLIER, "SUP-1", CreditTermType.PREPAID),
            )
        }
        assertThat(dupCp.code).isEqualTo(BusinessException.CREDIT_TERM_DUPLICATE)

        val updated = service.update(
            "CT-1",
            UpdateCreditTermRequest(CreditTermType.MONTHLY_CLOSE, cutoffDay = 25, paymentDay = 10, defaultCurrency = "CNY"),
        )
        assertThat(updated.termType).isEqualTo(CreditTermType.MONTHLY_CLOSE)
        assertThat(updated.cutoffDay).isEqualTo(25)

        val missing = assertThrows(BusinessException::class.java) { service.getByCode("NOPE") }
        assertThat(missing.code).isEqualTo(BusinessException.CREDIT_TERM_NOT_FOUND)
    }
}
