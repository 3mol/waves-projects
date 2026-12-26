package cc.miaooo.waves.ordersync

import cc.miaooo.waves.common.enum.SalesPlatform

/**
 * 外部平台订单同步端口。
 *
 * 每个外部平台（Amazon / Shopify / eBay / Mock 等）对应一个实现并注册为 bean，
 * [SyncSchedulingConfig] 自动收集所有 `OrderSynchronizer` bean 并按各自 [intervalMs]
 * 调度。新增平台 = 新增一个实现类，调度层零改动。
 *
 * 实现要点：
 * - `pull()` 必须自行处理「无新订单」语义（返回空列表，不抛异常），单轮失败不阻塞下一轮。
 * - 同步器只负责拉取并产出 [PlatformOrder]，投递 Kafka 由 [PlatformOrderPublisher] 完成。
 */
interface OrderSynchronizer {

    /** 该同步器对应的平台。用于调度、统计聚合、admin endpoint 路由。 */
    val platform: SalesPlatform

    /** 是否启用调度注册；默认启用，供实现类按运行期配置开关（兼容 Native AOT）。 */
    val enabled: Boolean get() = true

    /** 拉单间隔（毫秒）。调度器按此值注册 fixed-delay 任务。 */
    val intervalMs: Long

    /** 启动后首次拉取的延迟（毫秒），默认 0。 */
    val initialDelayMs: Long get() = 0L

    /**
     * 执行一轮拉取，返回 0..N 个平台订单。调度器把结果交给 publisher 投递到 Kafka。
     *
     * 实现约定：
     * - 「无新订单」返回空列表，不要抛异常。
     * - 临时故障（网络/限流）应在本方法内消化并返回空列表，避免阻塞调度线程。
     */
    fun pull(): List<PlatformOrder>

    /** 本轮拉取结果全部成功投递 Kafka 后的回调，供真实平台同步器安全推进游标。 */
    fun onBatchPublished(orders: List<PlatformOrder>) {}
}
