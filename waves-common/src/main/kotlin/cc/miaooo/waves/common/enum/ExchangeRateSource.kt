package cc.miaooo.waves.common.enum

/**
 * 汇率来源（`exchange_rate.source`，`waves-base` 汇率主数据及其 Feign 契约共用）。
 * - [MANUAL] / [SYSTEM_SEED]：持久化取值；
 * - [IDENTITY]：仅出现在汇率解析结果中——源币种与目标币种相同时不查库，直接返回恒等汇率 1。
 */
enum class ExchangeRateSource(val description: String) {
    MANUAL("手工维护"),
    SYSTEM_SEED("系统预置"),
    IDENTITY("同币种恒等汇率"),
}
