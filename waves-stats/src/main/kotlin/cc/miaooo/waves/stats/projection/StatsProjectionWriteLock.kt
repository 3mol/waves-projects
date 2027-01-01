package cc.miaooo.waves.stats.projection

import org.springframework.stereotype.Component
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * 统计投影进程内写互斥锁：
 * 必须在 `@Transactional` 代理边界之外获取与释放，确保 9 个并发 `@KafkaListener` 线程
 * 以及 `StatsRebuildService` 串行提交事务，避免同日宽表 read-modify-write 丢失更新
 * 与首次建行主键冲突。
 */
@Component
class StatsProjectionWriteLock {
    private val lock = ReentrantLock()

    fun <T> withLock(block: () -> T): T = lock.withLock(block)
}
