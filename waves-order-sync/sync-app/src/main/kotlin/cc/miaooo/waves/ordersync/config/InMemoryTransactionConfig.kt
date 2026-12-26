package cc.miaooo.waves.ordersync.config

import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Profile
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.support.AbstractPlatformTransactionManager
import org.springframework.transaction.support.DefaultTransactionStatus

/**
 * in-memory profile 下的空操作事务管理器：排除 DataSource/JPA 自动配置后满足 `@Transactional` 代理契约。
 */
@Configuration
@Profile("in-memory")
class InMemoryTransactionConfig {

    @Bean
    fun transactionManager(): PlatformTransactionManager =
        object : AbstractPlatformTransactionManager() {
            override fun doGetTransaction(): Any = Any()
            override fun doBegin(transaction: Any, definition: TransactionDefinition) {}
            override fun doCommit(status: DefaultTransactionStatus) {}
            override fun doRollback(status: DefaultTransactionStatus) {}
        }
}
