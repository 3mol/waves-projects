package cc.miaooo.waves.ordersync.spi

/**
 * 外部渠道集成统一异常基类。
 */
abstract class PlatformIntegrationException(
    val adapterName: String,
    message: String,
    cause: Throwable? = null,
) : RuntimeException(message, cause)

/**
 * 可重试异常（超时、连接重置、HTTP 429 / 5xx）——上抛交由 Kafka `DefaultErrorHandler` 退避重试与 DLT 归档。
 */
class PlatformRetryableException(
    adapterName: String,
    val httpStatus: Int? = null,
    message: String,
    cause: Throwable? = null,
) : PlatformIntegrationException(adapterName, message, cause)

/**
 * 永久性异常（SKU 不存在、已发货不可取消、HTTP 4xx 参数校验失败）——台账明确落 `FAILED`，人工修正后可重试。
 */
class PlatformPermanentException(
    adapterName: String,
    val errorCode: String? = null,
    message: String,
    cause: Throwable? = null,
) : PlatformIntegrationException(adapterName, message, cause)
