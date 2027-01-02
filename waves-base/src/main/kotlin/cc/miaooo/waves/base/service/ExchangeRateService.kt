package cc.miaooo.waves.base.service

import cc.miaooo.waves.base.dto.CreateExchangeRateRequest
import cc.miaooo.waves.base.dto.ExchangeRateResponse
import cc.miaooo.waves.base.dto.ResolvedExchangeRateResponse
import cc.miaooo.waves.base.dto.UpdateExchangeRateRequest
import cc.miaooo.waves.base.entity.ExchangeRate
import cc.miaooo.waves.base.repository.ExchangeRateRepository
import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.enum.ExchangeRateSource
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.common.security.AuthContextHolder
import org.slf4j.LoggerFactory
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate

/**
 * 汇率主数据服务（全仓统一汇率事实源）。
 * 双 Profile 一致性约定：
 * - 汇率统一舍入到 6 位小数后再落库——否则 PostgreSQL 的 NUMERIC(19, 6) 会自行舍入而内存实现保留原值；
 * - 唯一键 `(fromCurrency, toCurrency, effectiveDate)` 在 Service 预检，并由仓储兜底（db = 唯一索引，in-memory = 写锁内判重）。
 */
@Service
@Transactional
class ExchangeRateService(
    private val exchangeRateRepository: ExchangeRateRepository,
    private val dictService: DictService,
) {

    private val log = LoggerFactory.getLogger(javaClass)

    fun create(request: CreateExchangeRateRequest): ExchangeRateResponse {
        val from = requireCurrency(request.fromCurrency)
        val to = requireCurrency(request.toCurrency)
        requireCurrenciesEnabled(from, to)
        val input = validateInput(
            rawRate = request.rate,
            rawEffectiveDate = request.effectiveDate,
            rawStatus = STATUS_ENABLED,
            rawRemark = request.remark,
            sameCurrency = from == to,
        )
        requireUniqueKey(from, to, input.effectiveDate)
        val saved = exchangeRateRepository.save(input.toNewEntity(from, to))
        log.info(
            "新增汇率: from={}, to={}, rate={}, effectiveDate={}, operator={}",
            from, to, saved.rate, input.effectiveDate, AuthContextHolder.currentUserCode(),
        )
        return toResponse(saved)
    }

    fun update(id: Long, request: UpdateExchangeRateRequest): ExchangeRateResponse {
        val entity = requireExistingRate(id)
        // 先完成全部校验再修改实体：in-memory profile 下 findById 返回的就是仓储内的同一实例，
        // 边校验边改会在校验失败时留下被改了一半的记录
        val input = validateInput(
            rawRate = request.rate,
            rawEffectiveDate = request.effectiveDate,
            rawStatus = request.status,
            rawRemark = request.remark,
            sameCurrency = entity.fromCurrency == entity.toCurrency,
        )
        // 生效日期不变时唯一键仍是记录自己，无需判重
        if (input.effectiveDate != entity.effectiveDate) {
            requireUniqueKey(entity.fromCurrency, entity.toCurrency, input.effectiveDate)
        }
        val previousRate = entity.rate
        val saved = exchangeRateRepository.save(input.applyTo(entity))
        log.info(
            "更新汇率: id={}, from={}, to={}, rate {} -> {}, effectiveDate={}, status={}, operator={}",
            id, saved.fromCurrency, saved.toCurrency, previousRate, saved.rate, input.effectiveDate, input.status,
            AuthContextHolder.currentUserCode(),
        )
        return toResponse(saved)
    }

    @Transactional(readOnly = true)
    fun list(
        pageable: Pageable,
        fromCurrency: String? = null,
        toCurrency: String? = null,
        status: Int? = null,
    ): PageResponse<ExchangeRateResponse> {
        return exchangeRateRepository
            .search(normalizeFilter(fromCurrency), normalizeFilter(toCurrency), status, pageable)
            .toResponse(::toResponse)
    }

    /**
     * 按 `asOfDate` 解析 `from -> to` 的生效汇率：
     * 1. 同币种直接返回恒等汇率（不查库）；
     * 2. 正向启用记录 `from -> to` 中 `effectiveDate <= asOfDate` 的最新一条；
     * 3. 无正向记录时取反向 `to -> from` 的最新一条并取倒数（6 位小数 HALF_UP），标记 `inverted = true`；
     * 4. 仍未命中抛 [BusinessException.EXCHANGE_RATE_NOT_FOUND]。
     * 币种入参可为 null（HTTP 缺参）：统一按空值校验抛 [BusinessException.EXCHANGE_RATE_INVALID]。
     */
    @Transactional(readOnly = true)
    fun resolveRate(
        fromCurrency: String?,
        toCurrency: String?,
        asOfDate: LocalDate = LocalDate.now(),
    ): ResolvedExchangeRateResponse {
        val from = requireCurrency(fromCurrency)
        val to = requireCurrency(toCurrency)
        requireCurrenciesEnabled(from, to)
        return toResolvedResponse(from, to, asOfDate, findApplicableRate(from, to, asOfDate))
    }

    /** 按解析规则查得命中依据：同币种恒等、正向记录，或反向记录（需取倒数）。 */
    private fun findApplicableRate(fromCurrency: String, toCurrency: String, asOfDate: LocalDate): RateMatch {
        if (fromCurrency == toCurrency) {
            return RateMatch.Identity
        }
        val forward = exchangeRateRepository.findEffective(fromCurrency, toCurrency, asOfDate)
        if (forward != null) {
            return RateMatch.Direct(forward)
        }
        val reverse = exchangeRateRepository.findEffective(toCurrency, fromCurrency, asOfDate)
        if (reverse == null) {
            log.warn("未找到生效汇率: from={}, to={}, asOf={}", fromCurrency, toCurrency, asOfDate)
            throw BusinessException(
                BusinessException.EXCHANGE_RATE_NOT_FOUND,
                "未找到生效汇率: $fromCurrency -> $toCurrency (asOf=$asOfDate)",
            )
        }
        return RateMatch.Inverted(reverse)
    }

    private fun toResolvedResponse(
        fromCurrency: String,
        toCurrency: String,
        asOfDate: LocalDate,
        match: RateMatch,
    ): ResolvedExchangeRateResponse = when (match) {
        RateMatch.Identity -> ResolvedExchangeRateResponse(
            fromCurrency = fromCurrency,
            toCurrency = toCurrency,
            rate = IDENTITY_RATE,
            effectiveDate = asOfDate,
            asOfDate = asOfDate,
            inverted = false,
            source = ExchangeRateSource.IDENTITY,
        )
        is RateMatch.Direct -> resolvedOf(fromCurrency, toCurrency, asOfDate, match.record, inverted = false, rate = match.record.rate)
        is RateMatch.Inverted -> resolvedOf(
            fromCurrency,
            toCurrency,
            asOfDate,
            match.record,
            inverted = true,
            rate = IDENTITY_RATE.divide(match.record.rate, RATE_SCALE, RoundingMode.HALF_UP),
        )
    }

    private fun resolvedOf(
        fromCurrency: String,
        toCurrency: String,
        asOfDate: LocalDate,
        record: ExchangeRate,
        inverted: Boolean,
        rate: BigDecimal,
    ) = ResolvedExchangeRateResponse(
        fromCurrency = fromCurrency,
        toCurrency = toCurrency,
        rate = rate,
        effectiveDate = record.effectiveDate,
        asOfDate = asOfDate,
        inverted = inverted,
        source = record.source,
    )

    private fun requireExistingRate(id: Long): ExchangeRate = exchangeRateRepository.findById(id)
        ?: throw BusinessException(BusinessException.EXCHANGE_RATE_NOT_FOUND, "汇率记录不存在: id=$id")

    private fun requireUniqueKey(fromCurrency: String, toCurrency: String, effectiveDate: LocalDate) {
        if (exchangeRateRepository.existsByFromCurrencyAndToCurrencyAndEffectiveDate(fromCurrency, toCurrency, effectiveDate)) {
            throw BusinessException(
                BusinessException.EXCHANGE_RATE_INVALID,
                "汇率已存在: $fromCurrency->$toCurrency 生效日期 $effectiveDate",
            )
        }
    }

    private fun requireCurrency(raw: String?): String = normalizeFilter(raw)
        ?: throw BusinessException(BusinessException.EXCHANGE_RATE_INVALID, "币种代码不能为空")

    private fun requireCurrenciesEnabled(fromCurrency: String, toCurrency: String) {
        val check = dictService.validateCodes(CURRENCY_DICT_TYPE, listOf(fromCurrency, toCurrency))
        if (!check.valid) {
            throw BusinessException(
                BusinessException.DICT_ITEM_NOT_FOUND,
                "无效的币种代码: ${check.invalidCodes.joinToString()}",
            )
        }
    }

    /** 校验并归一化汇率记录的可编辑字段；全部通过后才返回，供新建与更新共用同一套规则。 */
    private fun validateInput(
        rawRate: BigDecimal?,
        rawEffectiveDate: LocalDate?,
        rawStatus: Int,
        rawRemark: String?,
        sameCurrency: Boolean,
    ): RateInput {
        if (rawRate == null) {
            throw BusinessException(BusinessException.EXCHANGE_RATE_INVALID, "汇率不能为空")
        }
        val rate = rawRate.setScale(RATE_SCALE, RoundingMode.HALF_UP)
        if (rate.signum() <= 0) {
            throw BusinessException(BusinessException.EXCHANGE_RATE_INVALID, "汇率必须大于 0: $rawRate")
        }
        if (rate.precision() - RATE_SCALE > RATE_INTEGER_DIGITS) {
            throw BusinessException(BusinessException.EXCHANGE_RATE_INVALID, "汇率超出允许范围（最多 13 位整数）: $rawRate")
        }
        if (sameCurrency && rate != IDENTITY_RATE) {
            throw BusinessException(BusinessException.EXCHANGE_RATE_INVALID, "同币种汇率必须为 1: $rate")
        }
        if (rawEffectiveDate == null) {
            throw BusinessException(BusinessException.EXCHANGE_RATE_INVALID, "生效日期不能为空")
        }
        if (rawStatus != STATUS_ENABLED && rawStatus != STATUS_DISABLED) {
            throw BusinessException(BusinessException.EXCHANGE_RATE_INVALID, "状态仅支持 1（启用）或 0（停用）: $rawStatus")
        }
        val remark = rawRemark?.trim()?.takeIf { it.isNotEmpty() }
        if (remark != null && remark.length > REMARK_MAX_LENGTH) {
            throw BusinessException(BusinessException.EXCHANGE_RATE_INVALID, "备注长度不能超过 $REMARK_MAX_LENGTH 个字符")
        }
        return RateInput(rate = rate, effectiveDate = rawEffectiveDate, status = rawStatus, remark = remark)
    }

    /** 列表过滤条件与币种入参共用的归一化：去首尾空白并转大写，空白串视为未传。 */
    private fun normalizeFilter(raw: String?): String? = raw?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }

    private fun toResponse(entity: ExchangeRate): ExchangeRateResponse = ExchangeRateResponse(
        id = entity.id,
        fromCurrency = entity.fromCurrency,
        toCurrency = entity.toCurrency,
        rate = entity.rate,
        effectiveDate = entity.effectiveDate,
        source = entity.source,
        remark = entity.remark,
        status = entity.status,
        createdAt = entity.createdAt,
        updatedAt = entity.updatedAt,
    )

    /** 汇率解析的命中依据。 */
    private sealed interface RateMatch {
        object Identity : RateMatch
        class Direct(val record: ExchangeRate) : RateMatch
        class Inverted(val record: ExchangeRate) : RateMatch
    }

    /** 已通过校验的汇率可编辑字段（值对象），负责自身到实体的映射，映射过程不访问数据库。 */
    private class RateInput(
        val rate: BigDecimal,
        val effectiveDate: LocalDate,
        val status: Int,
        val remark: String?,
    ) {
        fun toNewEntity(fromCurrency: String, toCurrency: String): ExchangeRate = ExchangeRate().apply {
            this.fromCurrency = fromCurrency
            this.toCurrency = toCurrency
            this.rate = this@RateInput.rate
            effectiveDate = this@RateInput.effectiveDate
            source = ExchangeRateSource.MANUAL
            remark = this@RateInput.remark
            this.status = this@RateInput.status
        }

        fun applyTo(entity: ExchangeRate): ExchangeRate = entity.apply {
            rate = this@RateInput.rate
            effectiveDate = this@RateInput.effectiveDate
            status = this@RateInput.status
            remark = this@RateInput.remark
        }
    }

    private companion object {
        const val CURRENCY_DICT_TYPE = "CURRENCY"
        const val STATUS_ENABLED = 1
        const val STATUS_DISABLED = 0
        const val RATE_SCALE = 6

        /** 与 Flyway 列 NUMERIC(19, 6) 的整数位对齐 */
        const val RATE_INTEGER_DIGITS = 13
        const val REMARK_MAX_LENGTH = 255
        val IDENTITY_RATE: BigDecimal = BigDecimal.ONE.setScale(RATE_SCALE)
    }
}
