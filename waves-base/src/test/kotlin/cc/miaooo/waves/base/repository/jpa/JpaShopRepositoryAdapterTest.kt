package cc.miaooo.waves.base.repository.jpa

import cc.miaooo.waves.base.entity.Shop
import cc.miaooo.waves.common.enum.SalesPlatform
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager

@DataJpaTest(
    properties = [
        "spring.profiles.active=jpa-test",
        "spring.datasource.url=jdbc:h2:mem:shop-secret;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.flyway.enabled=false",
    ],
)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class JpaShopRepositoryAdapterTest {

    @Autowired
    private lateinit var inner: JpaShopRepositoryInner

    @Autowired
    private lateinit var em: TestEntityManager

    private lateinit var adapter: JpaShopRepositoryAdapter

    @BeforeEach
    fun setUp() {
        adapter = JpaShopRepositoryAdapter(inner)
    }

    @Test
    fun `persists and reloads Shop secretConfigJson losslessly`() {
        val rawConfig = """{"authorized":true,"secret":{"type":"MEDUSA","secretApiKey":"sk_test_123456","baseUrl":"http://localhost:9000"}}"""
        val saved = adapter.save(
            Shop().apply {
                shopCode = "MEDUSA"
                shopName = "Medusa Store"
                salesPlatform = SalesPlatform.INDEPENDENT
                status = 1
                secretConfigJson = rawConfig
            },
        )
        em.flush()
        em.clear()

        val loaded = adapter.findByShopCode("MEDUSA")
        assertThat(loaded).isNotNull
        assertThat(loaded!!.id).isEqualTo(saved.id)
        assertThat(loaded.secretConfigJson).isEqualTo(rawConfig)
    }
}
