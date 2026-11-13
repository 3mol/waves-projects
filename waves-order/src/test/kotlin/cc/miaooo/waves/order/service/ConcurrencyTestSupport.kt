package cc.miaooo.waves.order.service

import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * #23 并发单测辅助：让 N 个任务在同一栅栏上同时放行，尽量压出 check-then-act 竞态窗口。
 *
 * 返回与任务一一对应的结果：成功为 `null`，失败为捕获的异常。
 * 使用独立的就绪/放行双栅栏，确保所有任务真正并发进入临界段，
 * 而不是被线程池调度自然错开（那样测不出竞态，只会偶尔通过）。
 */
fun runConcurrently(tasks: List<() -> Unit>): List<Throwable?> {
    val startGate = CountDownLatch(1)
    val readyGate = CountDownLatch(tasks.size)
    val doneGate = CountDownLatch(tasks.size)
    val outcomes: MutableList<Throwable?> = Collections.synchronizedList(MutableList(tasks.size) { null })
    val pool: ExecutorService = Executors.newFixedThreadPool(tasks.size)
    try {
        tasks.forEachIndexed { index, task ->
            pool.submit {
                readyGate.countDown()
                startGate.await()
                try {
                    task()
                } catch (t: Throwable) {
                    outcomes[index] = t
                } finally {
                    doneGate.countDown()
                }
            }
        }
        check(readyGate.await(5, TimeUnit.SECONDS)) { "并发任务未全部就绪" }
        startGate.countDown()
        check(doneGate.await(30, TimeUnit.SECONDS)) { "并发任务超时未完成" }
    } finally {
        pool.shutdownNow()
    }
    return outcomes.toList()
}
