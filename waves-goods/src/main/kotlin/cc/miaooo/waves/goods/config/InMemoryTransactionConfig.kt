package cc.miaooo.waves.goods.config

import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Profile
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.support.AbstractPlatformTransactionManager
import org.springframework.transaction.support.DefaultTransactionStatus

/**
 * in-memory profile 的事务支撑：排除 DataSource/JPA 自动配置后容器里没有
 * JpaTransactionManager，而 @Transactional 代理创建时必须有 PlatformTransactionManager。
 * begin/commit/rollback 全空操作——内存仓储本身无回滚语义，仅满足代理契约
 * （与 goods 既有 WebTest 的 NoOp 事务管理器同思路；spring-tx 无现成的无资源实现）。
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
