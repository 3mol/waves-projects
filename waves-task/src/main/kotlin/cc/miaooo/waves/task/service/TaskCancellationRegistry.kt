package cc.miaooo.waves.task.service

import org.springframework.stereotype.Component
import java.util.concurrent.ConcurrentHashMap

/**
 * 内存取消标记：cancel() 同步置位，executor 逐行检查，任务终结时清除。
 *
 * 弥补 db profile 下 executor 持有持久化上下文缓存实体、事务内重读
 * 永远看不到已提交 CANCELLED 的问题（配合 ImportExecutor 的按行短事务，
 * RUNNING 中 cancel 秒级生效且不阻塞在行锁上）。
 */
@Component
class TaskCancellationRegistry {

    private val cancelledCodes = ConcurrentHashMap.newKeySet<String>()

    fun cancel(taskCode: String) {
        cancelledCodes += taskCode
    }

    fun isCancelled(taskCode: String): Boolean = taskCode in cancelledCodes

    fun clear(taskCode: String) {
        cancelledCodes -= taskCode
    }
}
