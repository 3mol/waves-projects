package cc.miaooo.waves.base.repository.jpa

import cc.miaooo.waves.base.entity.ExchangeRate
import cc.miaooo.waves.common.enum.ExchangeRateSource
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.orm.ObjectOptimisticLockingFailureException
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager
import org.springframework.data.domain.PageRequest
import java.math.BigDecimal
import java.time.LocalDate

/**
 * JPA 汇率仓储适配器测试：在 H2（PostgreSQL 兼容模式）上真实执行 JPQL 与派生查询，
 * 守护可空过滤条件、生效汇率取数与排序分页语义。适配器按 db profile 装配，这里直接构造，
 * 使测试不依赖 db profile 也能覆盖到它。
 */
@DataJpaTest(
    properties = [
        // application.yml 默认激活 in-memory profile 并排除了 DataSource/JPA 自动配置，此处改用独立 profile
        "spring.profiles.active=jpa-test",
        "spring.datasource.url=jdbc:h2:mem:exchange-rate;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.flyway.enabled=false",
    ],
)
// 使用上面显式配置的 H2，不交给 Spring Boot 随机生成内嵌库
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Tag("exchange-rate")
class JpaExchangeRateRepositoryAdapterTest {

    @Autowired
    private lateinit var inner: JpaExchangeRateRepositoryInner

    @Autowired
    private lateinit var em: TestEntityManager

    private lateinit var adapter: JpaExchangeRateRepositoryAdapter

    private val seedDate: LocalDate = LocalDate.of(2026, 1, 1)

    @BeforeEach
    fun setUp() {
        adapter = JpaExchangeRateRepositoryAdapter(inner)
    }

    @Test
    @DisplayName("基础读写：save 分配主键，findById / findAll / 分页 / deleteById 正常委托")
    fun delegatesCrudOperations() {
        val saved = adapter.save(rate("USD", "CNY", "7.200000", seedDate))
        adapter.save(rate("EUR", "CNY", "7.850000", seedDate))

        assertThat(saved.id).isNotNull()
        assertThat(adapter.findById(saved.id!!)).isEqualTo(saved)
        assertThat(adapter.findById(Long.MAX_VALUE)).isNull()
        assertThat(adapter.findAll()).hasSize(2)
        assertThat(adapter.findAll(PageRequest.of(0, 1)).totalElements).isEqualTo(2L)
        assertThat(adapter.findAll(PageRequest.of(0, 1)).content).hasSize(1)

        assertThat(adapter.deleteById(saved.id!!)).isTrue()
        assertThat(adapter.deleteById(saved.id!!)).isFalse()
        assertThat(adapter.findAll()).hasSize(1)
    }

    @Test
    @DisplayName("持久化往返：枚举按名称、汇率保留 6 位小数、生效日期无损")
    fun persistsEnumScaleAndDate() {
        val saved = adapter.save(rate("JPY", "CNY", "0.048000", seedDate).apply { remark = "预置汇率" })
        em.flush()
        em.clear()

        val loaded = adapter.findById(saved.id!!)!!

        assertThat(loaded.source).isEqualTo(ExchangeRateSource.SYSTEM_SEED)
        assertThat(loaded.rate).isEqualTo(BigDecimal("0.048000"))
        assertThat(loaded.effectiveDate).isEqualTo(seedDate)
        assertThat(loaded.remark).isEqualTo("预置汇率")
        assertThat(loaded.status).isEqualTo(1)
    }

    @Test
    @DisplayName("唯一键判重：按币种对 + 生效日期精确匹配")
    fun existsByPairAndEffectiveDate() {
        adapter.save(rate("USD", "CNY", "7.200000", seedDate))

        assertThat(adapter.existsByFromCurrencyAndToCurrencyAndEffectiveDate("USD", "CNY", seedDate)).isTrue()
        assertThat(adapter.existsByFromCurrencyAndToCurrencyAndEffectiveDate("usd", "CNY", seedDate)).isFalse()
        assertThat(adapter.existsByFromCurrencyAndToCurrencyAndEffectiveDate("CNY", "USD", seedDate)).isFalse()
        assertThat(adapter.existsByFromCurrencyAndToCurrencyAndEffectiveDate("USD", "CNY", seedDate.plusDays(1))).isFalse()
    }

    @Test
    @DisplayName("生效汇率：取 asOf 当日及之前最新的一条启用记录，停用记录不参与")
    fun findEffectiveReturnsLatestEnabledRecord() {
        adapter.save(rate("USD", "CNY", "7.100000", LocalDate.of(2026, 1, 1), status = 0))
        adapter.save(rate("USD", "CNY", "7.200000", LocalDate.of(2026, 2, 1)))
        adapter.save(rate("USD", "CNY", "7.300000", LocalDate.of(2026, 3, 1)))
        adapter.save(rate("USD", "EUR", "0.900000", LocalDate.of(2026, 1, 1)))

        val february = adapter.findEffective("USD", "CNY", LocalDate.of(2026, 2, 28))!!
        assertThat(february.rate).isEqualTo(BigDecimal("7.200000"))
        assertThat(february.effectiveDate).isEqualTo(LocalDate.of(2026, 2, 1))

        // 生效当日即命中
        assertThat(adapter.findEffective("USD", "CNY", LocalDate.of(2026, 3, 1))!!.rate).isEqualTo(BigDecimal("7.300000"))
        // 只跳过停用的 1 月记录，不影响更晚的启用记录
        assertThat(adapter.findEffective("USD", "CNY", LocalDate.of(2026, 1, 15))).isNull()
        // 币种方向不同不互通
        assertThat(adapter.findEffective("CNY", "USD", LocalDate.of(2026, 6, 1))).isNull()
        assertThat(adapter.findEffective("USD", "EUR", LocalDate.of(2026, 6, 1))!!.rate).isEqualTo(BigDecimal("0.900000"))
    }

    @Test
    @DisplayName("条件检索：三个可空过滤条件的 8 种组合均返回正确结果")
    fun searchHandlesEveryCombinationOfNullableFilters() {
        adapter.save(rate("USD", "CNY", "7.200000", seedDate))
        adapter.save(rate("USD", "EUR", "0.900000", seedDate))
        adapter.save(rate("EUR", "CNY", "7.850000", seedDate).apply { status = 0 })
        val cases = listOf(
            SearchCase(fromCurrency = null, toCurrency = null, status = null, expectedPairs = listOf("EUR->CNY", "USD->CNY", "USD->EUR")),
            SearchCase(fromCurrency = "USD", toCurrency = null, status = null, expectedPairs = listOf("USD->CNY", "USD->EUR")),
            SearchCase(fromCurrency = null, toCurrency = "CNY", status = null, expectedPairs = listOf("EUR->CNY", "USD->CNY")),
            SearchCase(fromCurrency = null, toCurrency = null, status = 1, expectedPairs = listOf("USD->CNY", "USD->EUR")),
            SearchCase(fromCurrency = "USD", toCurrency = "CNY", status = null, expectedPairs = listOf("USD->CNY")),
            SearchCase(fromCurrency = "USD", toCurrency = null, status = 1, expectedPairs = listOf("USD->CNY", "USD->EUR")),
            SearchCase(fromCurrency = null, toCurrency = "CNY", status = 0, expectedPairs = listOf("EUR->CNY")),
            SearchCase(fromCurrency = "EUR", toCurrency = "CNY", status = 0, expectedPairs = listOf("EUR->CNY")),
        )

        cases.forEach { case ->
            val page = adapter.search(case.fromCurrency, case.toCurrency, case.status, PageRequest.of(0, 20))

            assertThat(page.content.map { "${it.fromCurrency}->${it.toCurrency}" })
                .describedAs("检索条件: %s", case)
                .containsExactlyElementsOf(case.expectedPairs)
            assertThat(page.totalElements).isEqualTo(case.expectedPairs.size.toLong())
        }

        assertThat(adapter.search("USD", "GBP", null, PageRequest.of(0, 20)).totalElements).isZero()
        assertThat(adapter.search(null, null, 1, PageRequest.of(9, 2)).content).isEmpty()
    }

    @Test
    @DisplayName("条件检索：按币种对升序、生效日期降序，分页不重不漏")
    fun searchOrdersAndPaginates() {
        adapter.save(rate("USD", "CNY", "7.200000", LocalDate.of(2026, 1, 1)))
        adapter.save(rate("USD", "CNY", "7.300000", LocalDate.of(2026, 3, 1)))
        adapter.save(rate("USD", "CNY", "7.250000", LocalDate.of(2026, 2, 1)))
        adapter.save(rate("AUD", "CNY", "4.700000", LocalDate.of(2026, 1, 1)))
        adapter.save(rate("CNY", "AUD", "0.210000", LocalDate.of(2026, 1, 1)))

        val page0 = adapter.search(null, null, null, PageRequest.of(0, 3))
        val page1 = adapter.search(null, null, null, PageRequest.of(1, 3))

        assertThat(page0.content.map { "${it.fromCurrency}->${it.toCurrency}@${it.effectiveDate}" }).containsExactly(
            "AUD->CNY@2026-01-01",
            "CNY->AUD@2026-01-01",
            "USD->CNY@2026-03-01",
        )
        assertThat(page1.content.map { "${it.fromCurrency}->${it.toCurrency}@${it.effectiveDate}" }).containsExactly(
            "USD->CNY@2026-02-01",
            "USD->CNY@2026-01-01",
        )
        assertThat(page0.totalElements).isEqualTo(5L)
        assertThat(page1.totalElements).isEqualTo(5L)
    }

    @Test
    @DisplayName("乐观锁：更新时版本号自增，基于过期版本的更新被拒绝")
    fun optimisticLockRejectsStaleUpdate() {
        val saved = adapter.save(rate("USD", "CNY", "7.200000", seedDate))
        em.flush()
        em.clear()

        // stale 停留在 version=0 的快照；fresh 随后把库内版本推进到 1
        val stale = adapter.findById(saved.id!!)!!
        em.detach(stale)
        val fresh = adapter.findById(saved.id!!)!!
        fresh.rate = BigDecimal("7.300000")
        adapter.save(fresh)
        em.flush()
        assertThat(fresh.version).isEqualTo(1L)

        stale.rate = BigDecimal("7.900000")
        // Spring Data 仓储代理把 Jakarta OptimisticLockException 翻译为 9001 对应的 Spring 异常类型
        assertThatThrownBy {
            adapter.save(stale)
            em.flush()
        }.isInstanceOf(ObjectOptimisticLockingFailureException::class.java)

        em.clear()
        assertThat(adapter.findById(saved.id!!)!!.rate).isEqualTo(BigDecimal("7.300000"))
    }

    /** 一组检索条件及其应命中的币种对（按检索结果的返回顺序）。 */
    private data class SearchCase(
        val fromCurrency: String?,
        val toCurrency: String?,
        val status: Int?,
        val expectedPairs: List<String>,
    )

    private fun rate(
        fromCurrency: String,
        toCurrency: String,
        rate: String,
        effectiveDate: LocalDate,
        status: Int = 1,
    ): ExchangeRate = ExchangeRate().apply {
        this.fromCurrency = fromCurrency
        this.toCurrency = toCurrency
        this.rate = BigDecimal(rate)
        this.effectiveDate = effectiveDate
        source = ExchangeRateSource.SYSTEM_SEED
        this.status = status
    }
}
