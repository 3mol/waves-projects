package cc.miaooo.waves.settlement

import org.hamcrest.Matchers.containsString
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.http.MediaType
import org.springframework.test.context.TestPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.support.AbstractPlatformTransactionManager
import org.springframework.transaction.support.DefaultTransactionStatus

/**
 * 验证 settlement 删除本地 GlobalExceptionHandler 后，waves-common 的统一异常处理器
 * 经 auto-configuration 自动注册生效：@Valid 校验失败返回 ResponseDto 结构。
 *
 * settlement 类路径没有 openfeign，FeignClientExceptionHandler 应被 @ConditionalOnClass 跳过、
 * 基础处理器照常注册——本测试即是对该组合的端到端验证。
 *
 * in-memory profile 下没有真实 DataSource/Kafka broker：排除 db 相关 auto-configuration、
 * 关闭 Kafka listener 自启动，用空实现的 PlatformTransactionManager 满足 @Transactional 代理。
 */
@SpringBootTest(properties = [
    "spring.autoconfigure.exclude=" +
        "org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration," +
        "org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration," +
        "org.springframework.boot.autoconfigure.data.jpa.JpaRepositoriesAutoConfiguration",
])
@AutoConfigureMockMvc
@TestPropertySource(properties = [
    "spring.kafka.listener.auto-startup=false",
    "waves.auth.permission-report.enabled=false",
])
class GlobalExceptionHandlerWebTest {

    @Autowired
    private lateinit var mockMvc: MockMvc

    @TestConfiguration
    class NoDatabaseConfig {
        /** 无 DataSource 时的空事务管理器：@Transactional 只做 begin/commit 空操作 */
        @Bean
        fun testTransactionManager(): PlatformTransactionManager =
            object : AbstractPlatformTransactionManager() {
                override fun doGetTransaction(): Any = Any()
                override fun doBegin(transaction: Any, definition: TransactionDefinition) {}
                override fun doCommit(status: DefaultTransactionStatus) {}
                override fun doRollback(status: DefaultTransactionStatus) {}
            }
    }

    @Test
    fun `valid failure returns ResponseDto structure instead of spring default error json`() {
        // settlementOrderCode 为空串触发 @NotBlank；其余必填字段给合法值，
        // 保证请求能反序列化进 DTO、真正走到 @Valid 校验分支
        mockMvc.perform(
            post("/api/settlement-order")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {
                      "settlementOrderCode": "",
                      "direction": "PAYABLE",
                      "counterpartyType": "SUPPLIER",
                      "counterpartyCode": "SUP-1",
                      "periodStart": "2026-01-01",
                      "periodEnd": "2026-01-31"
                    }
                    """.trimIndent()
                )
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(400))
            .andExpect(jsonPath("$.message").value(containsString("settlementOrderCode: ")))
    }
}
