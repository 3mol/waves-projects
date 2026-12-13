package cc.miaooo.waves.base.service

import cc.miaooo.waves.base.dto.CreateExchangeRateRequest
import cc.miaooo.waves.base.dto.UpdateExchangeRateRequest
import cc.miaooo.waves.base.entity.ExchangeRate
import cc.miaooo.waves.base.repository.InMemoryDictItemRepository
import cc.miaooo.waves.base.repository.InMemoryDictTypeRepository
import cc.miaooo.waves.base.repository.InMemoryExchangeRateRepository
import cc.miaooo.waves.common.enum.ExchangeRateSource
import cc.miaooo.waves.common.exception.BusinessException
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.data.domain.PageRequest
import java.math.BigDecimal
import java.time.LocalDate

@Tag("exchange-rate")
class ExchangeRateServiceTest {

    private lateinit var rateRepo: InMemoryExchangeRateRepository
    private lateinit var service: ExchangeRateService

    private val seedDate: LocalDate = BuiltinExchangeRateSeeder.SEED_EFFECTIVE_DATE

    @BeforeEach
    fun setUp() {
        val typeRepo = InMemoryDictTypeRepository()
        val itemRepo = InMemoryDictItemRepository()
        BuiltinDictSeeder(typeRepo, itemRepo).seedAll()
        rateRepo = InMemoryExchangeRateRepository()
        BuiltinExchangeRateSeeder(rateRepo).seedAll()
        service = ExchangeRateService(rateRepo, DictService(typeRepo, itemRepo))
    }

    // ---- create ----

    @Test
    @DisplayName("新增汇率：币种统一大写、汇率按 6 位小数 HALF_UP 舍入，来源为手工维护")
    fun createNormalizesCurrencyAndRate() {
        val created = service.create(
            CreateExchangeRateRequest(
                fromCurrency = " usd ",
                toCurrency = "cny",
                rate = BigDecimal("7.1234567"),
                effectiveDate = LocalDate.of(2026, 2, 1),
                remark = "  2 月调价  ",
            ),
        )

        assertThat(created.id).isNotNull()
        assertThat(created.fromCurrency).isEqualTo("USD")
        assertThat(created.toCurrency).isEqualTo("CNY")
        assertThat(created.rate).isEqualTo(BigDecimal("7.123457"))
        assertThat(created.effectiveDate).isEqualTo(LocalDate.of(2026, 2, 1))
        assertThat(created.source).isEqualTo(ExchangeRateSource.MANUAL)
        assertThat(created.remark).isEqualTo("2 月调价")
        assertThat(created.status).isEqualTo(1)
    }

    @Test
    @DisplayName("新增汇率：同币种对同生效日期已存在时抛 9109，且不落库")
    fun createRejectsDuplicatePairAndDate() {
        val before = rateRepo.findAll().size

        val ex = assertBusinessError(9109) { service.create(request()) }

        assertThat(ex.message).contains("USD->CNY", "2026-01-01")
        assertThat(rateRepo.findAll()).hasSize(before)
    }

    @Test
    @DisplayName("新增汇率：汇率为空、小于等于 0、舍入后为 0 或超出精度时抛 9109")
    fun createRejectsInvalidRate() {
        val nullRate = assertBusinessError(9109) { service.create(request(rate = null)) }
        assertThat(nullRate.message).contains("汇率不能为空")

        assertBusinessError(9109) { service.create(request(rate = BigDecimal.ZERO)) }
        assertBusinessError(9109) { service.create(request(rate = BigDecimal("-7.2"))) }
        // 0.0000004 舍入到 6 位小数后为 0，必须拒绝，避免与 db profile（NUMERIC 舍入）行为不一致
        assertBusinessError(9109) { service.create(request(rate = BigDecimal("0.0000004"))) }
        // NUMERIC(19, 6) 最多 13 位整数
        assertBusinessError(9109) { service.create(request(rate = BigDecimal("12345678901234.5"))) }
        assertThat(rateRepo.findAll()).hasSize(7)
    }

    @Test
    @DisplayName("新增汇率：同币种汇率必须为 1")
    fun createRequiresIdentityRateForSameCurrency() {
        val sameCurrencyRate = assertBusinessError(9109) {
            service.create(
                CreateExchangeRateRequest(
                    fromCurrency = "EUR",
                    toCurrency = "EUR",
                    rate = BigDecimal("1.2"),
                    effectiveDate = LocalDate.of(2026, 2, 1),
                ),
            )
        }
        assertThat(sameCurrencyRate.message).contains("同币种汇率必须为 1")

        val identity = service.create(
            CreateExchangeRateRequest(
                fromCurrency = "EUR",
                toCurrency = "EUR",
                rate = BigDecimal.ONE,
                effectiveDate = LocalDate.of(2026, 2, 1),
            ),
        )
        assertThat(identity.rate).isEqualTo(BigDecimal("1.000000"))
    }

    @Test
    @DisplayName("新增汇率：币种为空抛 9109，币种不在 CURRENCY 字典时抛 9104")
    fun createRejectsInvalidCurrency() {
        val blank = assertBusinessError(9109) { service.create(request(fromCurrency = "  ")) }
        assertThat(blank.message).contains("币种代码不能为空")

        val unknown = assertBusinessError(BusinessException.DICT_ITEM_NOT_FOUND) {
            service.create(request(toCurrency = "ZZZ"))
        }
        assertThat(unknown.message).contains("ZZZ")
    }

    @Test
    @DisplayName("新增汇率：生效日期为空抛 9109，备注恰为上限可保存、超长抛 9109")
    fun createRejectsMissingEffectiveDateAndOverlongRemark() {
        val missingDate = assertBusinessError(9109) { service.create(request(effectiveDate = null)) }
        assertThat(missingDate.message).contains("生效日期不能为空")

        val maxRemark = "备".repeat(255)
        assertThat(service.create(request(effectiveDate = LocalDate.of(2026, 2, 1), remark = maxRemark)).remark)
            .hasSize(255)

        // 换一个未被占用的生效日期，确保失败原因只会是备注超长而不是唯一键重复
        assertBusinessError(9109) {
            service.create(request(effectiveDate = LocalDate.of(2026, 2, 2), remark = "${maxRemark}长"))
        }
    }

    // ---- update ----

    @Test
    @DisplayName("更新汇率：汇率、状态与备注整体覆盖，币种对保持不变")
    fun updateOverwritesRateStatusAndRemark() {
        val seedId = seedIdOf("USD")

        val updated = service.update(
            seedId,
            UpdateExchangeRateRequest(rate = BigDecimal("7.2500"), effectiveDate = seedDate, status = 0, remark = "已停用"),
        )

        assertThat(updated.id).isEqualTo(seedId)
        assertThat(updated.fromCurrency).isEqualTo("USD")
        assertThat(updated.toCurrency).isEqualTo("CNY")
        assertThat(updated.rate).isEqualTo(BigDecimal("7.250000"))
        assertThat(updated.effectiveDate).isEqualTo(seedDate)
        assertThat(updated.source).isEqualTo(ExchangeRateSource.SYSTEM_SEED)
        assertThat(updated.status).isEqualTo(0)
        assertThat(updated.remark).isEqualTo("已停用")
        assertThat(rateRepo.findById(seedId)!!.status).isEqualTo(0)
    }

    @Test
    @DisplayName("更新汇率：缺省状态为启用，备注传 null 清空")
    fun updateDefaultsStatusAndClearsRemark() {
        val created = service.create(request(effectiveDate = LocalDate.of(2026, 2, 1), remark = "待复核"))
        service.update(
            created.id!!,
            UpdateExchangeRateRequest(rate = BigDecimal("7.3"), effectiveDate = created.effectiveDate, status = 0, remark = "人工停用"),
        )

        val updated = service.update(
            created.id!!,
            UpdateExchangeRateRequest(rate = BigDecimal("7.3"), effectiveDate = created.effectiveDate),
        )

        assertThat(updated.status).isEqualTo(1)
        assertThat(updated.remark).isNull()
    }

    @Test
    @DisplayName("更新汇率：改到的生效日期已被同币种对的其他记录占用时抛 9109，原记录不被修改")
    fun updateRejectsEffectiveDateOccupiedByAnotherRecord() {
        val march = service.create(request(rate = BigDecimal("7.3"), effectiveDate = LocalDate.of(2026, 3, 1)))
        val april = service.create(request(rate = BigDecimal("7.4"), effectiveDate = LocalDate.of(2026, 4, 1)))

        assertBusinessError(9109) {
            service.update(april.id!!, UpdateExchangeRateRequest(rate = BigDecimal("7.9"), effectiveDate = march.effectiveDate))
        }

        // 校验先于修改：被拒绝的更新不得留下被改了一半的记录
        val untouched = rateRepo.findById(april.id!!)!!
        assertThat(untouched.rate).isEqualTo(BigDecimal("7.400000"))
        assertThat(untouched.effectiveDate).isEqualTo(LocalDate.of(2026, 4, 1))
    }

    @Test
    @DisplayName("更新汇率：生效日期不变时不把自身误判为重复")
    fun updateKeepsOwnEffectiveDateWithoutDuplicateError() {
        val updated = service.update(
            seedIdOf("EUR"),
            UpdateExchangeRateRequest(rate = BigDecimal("8.0"), effectiveDate = seedDate),
        )

        assertThat(updated.rate).isEqualTo(BigDecimal("8.000000"))
        assertThat(updated.effectiveDate).isEqualTo(seedDate)
    }

    @Test
    @DisplayName("更新汇率：记录不存在抛 9108，汇率或状态非法抛 9109")
    fun updateRejectsMissingRecordAndInvalidInput() {
        assertBusinessError(BusinessException.EXCHANGE_RATE_NOT_FOUND) {
            service.update(9999L, UpdateExchangeRateRequest(rate = BigDecimal.ONE))
        }
        val nullRate = assertBusinessError(9109) {
            service.update(seedIdOf("USD"), UpdateExchangeRateRequest(rate = null, effectiveDate = seedDate))
        }
        assertThat(nullRate.message).contains("汇率不能为空")

        // 带上合法的汇率与生效日期，确保失败原因只会是状态非法
        val invalidStatus = assertBusinessError(9109) {
            service.update(seedIdOf("USD"), UpdateExchangeRateRequest(rate = BigDecimal("7.2"), effectiveDate = seedDate, status = 2))
        }
        assertThat(invalidStatus.message).contains("状态仅支持")
        assertBusinessError(9109) {
            service.update(seedIdOf("USD"), UpdateExchangeRateRequest(rate = BigDecimal("7.2"), effectiveDate = seedDate, status = -1))
        }
    }

    // ---- list ----

    @Test
    @DisplayName("分页查询：按币种对与状态过滤，币种大小写不敏感，按币种对升序、生效日期降序")
    fun listFiltersByPairAndStatusWithStableOrdering() {
        service.create(request(rate = BigDecimal("7.3"), effectiveDate = LocalDate.of(2026, 3, 1)))
        service.update(seedIdOf("AUD"), UpdateExchangeRateRequest(rate = BigDecimal("4.7"), effectiveDate = seedDate, status = 0))

        assertThat(service.list(PageRequest.of(0, 20)).total).isEqualTo(8L)

        val usd = service.list(PageRequest.of(0, 20), fromCurrency = " usd ")
        assertThat(usd.content.map { it.effectiveDate }).containsExactly(LocalDate.of(2026, 3, 1), seedDate)

        assertThat(service.list(PageRequest.of(0, 20), toCurrency = "CNY", status = 1).total).isEqualTo(7L)
        assertThat(service.list(PageRequest.of(0, 20), status = 0).content.map { it.fromCurrency }).containsExactly("AUD")
        assertThat(service.list(PageRequest.of(0, 20), fromCurrency = "AUD", toCurrency = "CNY", status = 1).total).isZero()

        val firstPage = service.list(PageRequest.of(0, 2))
        assertThat(firstPage.content.map { it.fromCurrency }).containsExactly("AUD", "CAD")
        assertThat(service.list(PageRequest.of(9, 2)).content).isEmpty()
    }

    // ---- resolveRate ----

    @Test
    @DisplayName("解析汇率：返回 asOf 当日已生效的最新一条正向汇率")
    fun resolveReturnsLatestEffectiveForwardRate() {
        service.create(request(rate = BigDecimal("7.5"), effectiveDate = LocalDate.of(2026, 3, 1)))

        val january = service.resolveRate("usd", "cny", LocalDate.of(2026, 2, 1))
        assertThat(january.rate).isEqualTo(BigDecimal("7.200000"))
        assertThat(january.effectiveDate).isEqualTo(seedDate)
        assertThat(january.asOfDate).isEqualTo(LocalDate.of(2026, 2, 1))
        assertThat(january.inverted).isFalse()
        assertThat(january.source).isEqualTo(ExchangeRateSource.SYSTEM_SEED)

        // 生效当日即命中
        val march = service.resolveRate("USD", "CNY", LocalDate.of(2026, 3, 1))
        assertThat(march.rate).isEqualTo(BigDecimal("7.500000"))
        assertThat(march.effectiveDate).isEqualTo(LocalDate.of(2026, 3, 1))
    }

    @Test
    @DisplayName("解析汇率：无正向记录时取反向汇率倒数（6 位小数 HALF_UP）并标记 inverted")
    fun resolveFallsBackToInverseRate() {
        val asOf = LocalDate.of(2026, 6, 1)

        val cnyToUsd = service.resolveRate("CNY", "USD", asOf)
        assertThat(cnyToUsd.fromCurrency).isEqualTo("CNY")
        assertThat(cnyToUsd.toCurrency).isEqualTo("USD")
        // 1 / 7.2 = 0.13888...
        assertThat(cnyToUsd.rate).isEqualTo(BigDecimal("0.138889"))
        assertThat(cnyToUsd.effectiveDate).isEqualTo(seedDate)
        assertThat(cnyToUsd.inverted).isTrue()
        assertThat(cnyToUsd.source).isEqualTo(ExchangeRateSource.SYSTEM_SEED)

        // 1 / 0.048 = 20.8333...
        assertThat(service.resolveRate("CNY", "JPY", asOf).rate).isEqualTo(BigDecimal("20.833333"))
        // 1 / 7.85 = 0.1273885...，HALF_UP 进位
        assertThat(service.resolveRate("CNY", "EUR", asOf).rate).isEqualTo(BigDecimal("0.127389"))
    }

    @Test
    @DisplayName("解析汇率：正向记录尚未生效时回退到反向记录，反向同样取 asOf 当日已生效的最新一条")
    fun resolveFallsBackToInverseWhenForwardNotYetEffective() {
        // USD->GBP 要到 6 月才生效；此前只能用 GBP->USD 的反向记录
        service.create(request(fromCurrency = "USD", toCurrency = "GBP", rate = BigDecimal("1.3"), effectiveDate = LocalDate.of(2026, 6, 1)))
        service.create(request(fromCurrency = "GBP", toCurrency = "USD", rate = BigDecimal("0.150000"), effectiveDate = seedDate))
        service.create(request(fromCurrency = "GBP", toCurrency = "USD", rate = BigDecimal("0.140000"), effectiveDate = LocalDate.of(2026, 5, 1)))

        val april = service.resolveRate("USD", "GBP", LocalDate.of(2026, 4, 1))
        assertThat(april.inverted).isTrue()
        // 1 / 0.15 = 6.6666...
        assertThat(april.rate).isEqualTo(BigDecimal("6.666667"))
        assertThat(april.effectiveDate).isEqualTo(seedDate)

        val may = service.resolveRate("USD", "GBP", LocalDate.of(2026, 5, 1))
        assertThat(may.inverted).isTrue()
        // 1 / 0.14 = 7.142857...
        assertThat(may.rate).isEqualTo(BigDecimal("7.142857"))
        assertThat(may.effectiveDate).isEqualTo(LocalDate.of(2026, 5, 1))

        val july = service.resolveRate("USD", "GBP", LocalDate.of(2026, 7, 1))
        assertThat(july.inverted).isFalse()
        assertThat(july.rate).isEqualTo(BigDecimal("1.300000"))
        assertThat(july.effectiveDate).isEqualTo(LocalDate.of(2026, 6, 1))
    }

    @Test
    @DisplayName("解析汇率：停用的记录不参与解析，回退到其他启用记录或反向记录")
    fun resolveSkipsDisabledRecords() {
        service.create(request(rate = BigDecimal("7.3"), effectiveDate = LocalDate.of(2026, 2, 1)))
        service.update(seedIdOf("USD"), UpdateExchangeRateRequest(rate = BigDecimal("7.2"), effectiveDate = seedDate, status = 0))

        val afterFebruary = service.resolveRate("USD", "CNY", LocalDate.of(2026, 3, 1))
        assertThat(afterFebruary.rate).isEqualTo(BigDecimal("7.300000"))
        assertThat(afterFebruary.effectiveDate).isEqualTo(LocalDate.of(2026, 2, 1))

        // 2 月 1 日之前 USD->CNY 无启用记录，也没有 CNY->USD 记录
        assertBusinessError(BusinessException.EXCHANGE_RATE_NOT_FOUND) {
            service.resolveRate("USD", "CNY", LocalDate.of(2026, 1, 31))
        }
    }

    @Test
    @DisplayName("解析汇率：同币种直接返回恒等汇率，不读取库内记录")
    fun resolveReturnsIdentityForSameCurrency() {
        val asOf = LocalDate.of(2026, 5, 20)
        // 即使库内 CNY->CNY 记录已被停用，恒等汇率仍应可用
        service.update(seedIdOf("CNY"), UpdateExchangeRateRequest(rate = BigDecimal.ONE, effectiveDate = seedDate, status = 0))

        val identity = service.resolveRate(" cny ", "CNY", asOf)

        assertThat(identity.fromCurrency).isEqualTo("CNY")
        assertThat(identity.toCurrency).isEqualTo("CNY")
        assertThat(identity.rate).isEqualTo(BigDecimal("1.000000"))
        assertThat(identity.effectiveDate).isEqualTo(asOf)
        assertThat(identity.asOfDate).isEqualTo(asOf)
        assertThat(identity.inverted).isFalse()
        assertThat(identity.source).isEqualTo(ExchangeRateSource.IDENTITY)
    }

    @Test
    @DisplayName("解析汇率：币种为空抛 9109，币种不在 CURRENCY 字典时抛 9104")
    fun resolveRejectsInvalidCurrency() {
        assertBusinessError(9109) { service.resolveRate("", "CNY") }
        assertBusinessError(9109) { service.resolveRate("USD", "   ") }
        assertBusinessError(BusinessException.DICT_ITEM_NOT_FOUND) { service.resolveRate("USD", "HKD") }

        // 同币种也要先过字典校验，避免拼写错误的币种被恒等汇率静默放行
        assertBusinessError(BusinessException.DICT_ITEM_NOT_FOUND) { service.resolveRate("USDD", "USDD") }
    }

    @Test
    @DisplayName("解析汇率：正反向都没有生效记录时抛 9108")
    fun resolveThrowsNotFoundWhenNeitherDirectionExists() {
        val ex = assertBusinessError(BusinessException.EXCHANGE_RATE_NOT_FOUND) {
            service.resolveRate("USD", "EUR", LocalDate.of(2026, 6, 1))
        }

        assertThat(ex.message).contains("USD -> EUR", "2026-06-01")
        assertThat(BusinessException.EXCHANGE_RATE_NOT_FOUND).isEqualTo(9108)
        assertThat(BusinessException.EXCHANGE_RATE_INVALID).isEqualTo(9109)
    }

    @Test
    @DisplayName("解析汇率：早于全部生效日期时抛 9108")
    fun resolveThrowsNotFoundBeforeEarliestEffectiveDate() {
        assertBusinessError(BusinessException.EXCHANGE_RATE_NOT_FOUND) {
            service.resolveRate("USD", "CNY", LocalDate.of(2025, 12, 31))
        }
    }

    // ---- 仓储唯一键兜底 ----

    @Test
    @DisplayName("内存仓储直接写入重复唯一键时抛 9109，更新自身不被误拦")
    fun inMemoryRepositoryGuardsUniqueKeyOnSave() {
        val duplicate = ExchangeRate().apply {
            fromCurrency = "USD"
            toCurrency = "CNY"
            rate = BigDecimal("9")
            effectiveDate = seedDate
        }

        assertBusinessError(9109) { rateRepo.save(duplicate) }

        // 被拒绝的实体未被分配 id、未落库
        assertThat(duplicate.id).isNull()
        assertThat(rateRepo.findAll()).hasSize(7)

        val own = rateRepo.findById(seedIdOf("USD"))!!
        rateRepo.save(own.apply { remark = "仅改备注" })
        assertThat(rateRepo.findAll()).hasSize(7)
    }

    private fun request(
        fromCurrency: String? = "USD",
        toCurrency: String? = "CNY",
        rate: BigDecimal? = BigDecimal("7.2"),
        effectiveDate: LocalDate? = seedDate,
        remark: String? = null,
    ) = CreateExchangeRateRequest(
        fromCurrency = fromCurrency,
        toCurrency = toCurrency,
        rate = rate,
        effectiveDate = effectiveDate,
        remark = remark,
    )

    private fun seedIdOf(fromCurrency: String): Long =
        rateRepo.findAll().single { it.fromCurrency == fromCurrency && it.source == ExchangeRateSource.SYSTEM_SEED }.id!!

    private fun assertBusinessError(expectedCode: Int, block: () -> Unit): BusinessException {
        val ex = assertThrows(BusinessException::class.java, block)
        assertThat(ex.code).isEqualTo(expectedCode)
        return ex
    }
}
