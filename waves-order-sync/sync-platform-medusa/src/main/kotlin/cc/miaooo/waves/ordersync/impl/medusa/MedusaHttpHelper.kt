package cc.miaooo.waves.ordersync.impl.medusa

import cc.miaooo.waves.ordersync.spi.PlatformIntegrationException
import cc.miaooo.waves.ordersync.spi.PlatformPermanentException
import cc.miaooo.waves.ordersync.spi.PlatformRetryableException
import org.springframework.http.HttpStatus
import org.springframework.web.client.HttpClientErrorException
import org.springframework.web.client.HttpServerErrorException
import org.springframework.web.client.ResourceAccessException

/**
 * Medusa Admin HTTP 调用统一异常分级映射：
 * - `429` / `5xx` / 网络超时 / 其他未知异常 → [PlatformRetryableException]（上抛交由 Kafka 重试/DLT）
 * - 其余 `4xx` → [PlatformPermanentException]（台账落 `FAILED`，人工修正后重试）
 */
internal inline fun <T> callMedusa(adapterName: String, action: String, block: () -> T): T =
    try {
        block()
    } catch (ex: PlatformIntegrationException) {
        throw ex
    } catch (ex: HttpClientErrorException) {
        val statusCode = ex.statusCode.value()
        if (ex.statusCode == HttpStatus.TOO_MANY_REQUESTS) {
            throw PlatformRetryableException(
                adapterName = adapterName,
                httpStatus = statusCode,
                message = "Medusa $action 触发限流 (HTTP 429): ${ex.message}",
                cause = ex,
            )
        }
        throw PlatformPermanentException(
            adapterName = adapterName,
            errorCode = "HTTP_$statusCode",
            message = "Medusa $action 客户端错误 (HTTP $statusCode): ${ex.message}",
            cause = ex,
        )
    } catch (ex: HttpServerErrorException) {
        val statusCode = ex.statusCode.value()
        throw PlatformRetryableException(
            adapterName = adapterName,
            httpStatus = statusCode,
            message = "Medusa $action 服务端错误 (HTTP $statusCode): ${ex.message}",
            cause = ex,
        )
    } catch (ex: ResourceAccessException) {
        throw PlatformRetryableException(
            adapterName = adapterName,
            httpStatus = null,
            message = "Medusa $action 网络不可达/超时: ${ex.message}",
            cause = ex,
        )
    } catch (ex: Exception) {
        throw PlatformRetryableException(
            adapterName = adapterName,
            httpStatus = null,
            message = "Medusa $action 调用异常: ${ex.message}",
            cause = ex,
        )
    }
