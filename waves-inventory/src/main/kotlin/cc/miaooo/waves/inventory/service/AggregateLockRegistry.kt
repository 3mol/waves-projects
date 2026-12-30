package cc.miaooo.waves.inventory.service

import org.springframework.stereotype.Component
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantLock

/**
 * 聚合码粒度锁段（与 waves-transfer 的 AggregateLockRegistry 同款，#81）。
 * in-memory profile 下以进程内锁串行化同一出库单的并发确认，防「双过状态检查 → 双扣」；
 * db profile 由 OutboundOrder 的 @Version 乐观锁承接（9001 可重试）。
 */
@Component("inventoryAggregateLockRegistry")
class AggregateLockRegistry {

    private val locks = ConcurrentHashMap<String, ReentrantLock>()

    fun <T> withCodeLock(code: String, action: () -> T): T {
        val lock = locks.computeIfAbsent(code) { ReentrantLock() }
        lock.lock()
        return try {
            action()
        } finally {
            lock.unlock()
        }
    }
}
