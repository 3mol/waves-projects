package cc.miaooo.waves.ordersync.impl.medusa

/**
 * 线程级 Medusa 连接参数覆盖（用于单 `MedusaAdminClient` Bean 在多店铺场景下按目标店铺动态切换 `baseUrl` 与 `apiKey`）。
 * 保持 `MedusaAdminClient` 接口方法签名向后兼容且对 Mockito mock 零影响。
 */
internal data class MedusaConnectionOverride(
    val baseUrl: String,
    val apiKey: String,
)

internal object MedusaConnectionContext {

    private val current = ThreadLocal<MedusaConnectionOverride?>()

    fun get(): MedusaConnectionOverride? = current.get()

    fun <T> withConnection(baseUrl: String, apiKey: String, block: () -> T): T {
        val previous = current.get()
        current.set(MedusaConnectionOverride(baseUrl = baseUrl.trim(), apiKey = apiKey.trim()))
        return try {
            block()
        } finally {
            if (previous == null) {
                current.remove()
            } else {
                current.set(previous)
            }
        }
    }
}
