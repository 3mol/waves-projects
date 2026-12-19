package cc.miaooo.waves.settlement.service

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.enum.CounterpartyType
import cc.miaooo.waves.common.enum.CreditTermType
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.settlement.dto.CounterpartyCreditTermResponse
import cc.miaooo.waves.settlement.dto.UpdateCreditTermRequest
import cc.miaooo.waves.settlement.dto.UpsertCreditTermRequest
import cc.miaooo.waves.settlement.entity.CounterpartyCreditTerm
import cc.miaooo.waves.settlement.repository.CounterpartyCreditTermRepository
import org.springframework.data.domain.PageRequest
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
@Transactional
class CounterpartyCreditTermService(
    private val creditTermRepository: CounterpartyCreditTermRepository,
) {

    fun create(request: UpsertCreditTermRequest): CounterpartyCreditTermResponse {
        validateTermParams(request.termType, request.netDays, request.cutoffDay, request.paymentDay)
        if (creditTermRepository.findByTermCode(request.termCode) != null) {
            throw BusinessException(
                BusinessException.CREDIT_TERM_DUPLICATE,
                "账期编码已存在: ${request.termCode}",
            )
        }
        if (creditTermRepository.findByCounterparty(request.counterpartyType, request.counterpartyCode) != null) {
            throw BusinessException(
                BusinessException.CREDIT_TERM_DUPLICATE,
                "往来方账期配置已存在: ${request.counterpartyType}=${request.counterpartyCode}",
            )
        }
        val entity = CounterpartyCreditTerm().apply {
            termCode = request.termCode.trim()
            counterpartyType = request.counterpartyType
            counterpartyCode = request.counterpartyCode.trim()
            termType = request.termType
            netDays = request.netDays
            cutoffDay = request.cutoffDay
            paymentDay = request.paymentDay
            defaultCurrency = SettlementBaseFinanceClient.normalizeCurrency(request.defaultCurrency)
            creditLimitBase = request.creditLimitBase?.let { SettlementBaseFinanceClient.roundAmount(it) }
            status = request.status
        }
        return creditTermRepository.save(entity).toResponse()
    }

    fun update(termCode: String, request: UpdateCreditTermRequest): CounterpartyCreditTermResponse {
        validateTermParams(request.termType, request.netDays, request.cutoffDay, request.paymentDay)
        val entity = creditTermRepository.findByTermCode(termCode)
            ?: throw BusinessException(
                BusinessException.CREDIT_TERM_NOT_FOUND,
                "账期配置不存在: $termCode",
            )
        entity.termType = request.termType
        entity.netDays = request.netDays
        entity.cutoffDay = request.cutoffDay
        entity.paymentDay = request.paymentDay
        entity.defaultCurrency = SettlementBaseFinanceClient.normalizeCurrency(request.defaultCurrency)
        entity.creditLimitBase = request.creditLimitBase?.let { SettlementBaseFinanceClient.roundAmount(it) }
        entity.status = request.status
        return creditTermRepository.save(entity).toResponse()
    }

    @Transactional(readOnly = true)
    fun getByCode(termCode: String): CounterpartyCreditTermResponse {
        val entity = creditTermRepository.findByTermCode(termCode)
            ?: throw BusinessException(
                BusinessException.CREDIT_TERM_NOT_FOUND,
                "账期配置不存在: $termCode",
            )
        return entity.toResponse()
    }

    @Transactional(readOnly = true)
    fun list(
        counterpartyType: CounterpartyType? = null,
        counterpartyCode: String? = null,
        status: Int? = null,
        page: Int = 0,
        size: Int = 20,
    ): PageResponse<CounterpartyCreditTermResponse> =
        creditTermRepository.search(counterpartyType, counterpartyCode, status, PageRequest.of(page, size))
            .toResponse { it.toResponse() }

    private fun validateTermParams(
        termType: CreditTermType,
        netDays: Int,
        cutoffDay: Int?,
        paymentDay: Int?,
    ) {
        if (termType == CreditTermType.NET_DAYS && netDays < 0) {
            throw BusinessException(400, "NET_DAYS 账期天数不能为负")
        }
        if (termType == CreditTermType.MONTHLY_CLOSE) {
            if (cutoffDay == null || cutoffDay !in 1..31 || paymentDay == null || paymentDay !in 1..31) {
                throw BusinessException(400, "MONTHLY_CLOSE 账期必须提供合法的 cutoffDay/paymentDay (1..31)")
            }
        }
    }

    private fun CounterpartyCreditTerm.toResponse() = CounterpartyCreditTermResponse(
        id = id,
        termCode = termCode,
        counterpartyType = counterpartyType,
        counterpartyCode = counterpartyCode,
        termType = termType,
        netDays = netDays,
        cutoffDay = cutoffDay,
        paymentDay = paymentDay,
        defaultCurrency = defaultCurrency,
        creditLimitBase = creditLimitBase,
        status = status,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )
}
