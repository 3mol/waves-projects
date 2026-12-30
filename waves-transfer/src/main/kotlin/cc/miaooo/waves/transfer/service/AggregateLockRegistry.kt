package cc.miaooo.waves.transfer.service

import org.springframework.stereotype.Component
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantLock

/**
 * 聚合码粒度锁段（主文档 D4：锁内重读）。
 * in-memory profile 下以进程内锁串行化并发命令；db profile 由 @Version 乐观锁承接（9001 可重试）。
 */
@Component("transferAggregateLockRegistry")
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
