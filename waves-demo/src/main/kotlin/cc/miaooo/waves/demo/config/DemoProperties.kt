package cc.miaooo.waves.demo.config

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "waves.demo")
data class DemoProperties(
    var gatewayBaseUrl: String = "http://localhost:8080",
    var adminUsername: String = "admin",
    var adminPassword: String = "Admin@123456",
    var demoUserPassword: String = "Demo@123456",
    var autoSeed: Boolean = true,
    var autoStart: Boolean = true,
    var ringBufferSize: Int = 10_000,
    var initialStock: Int = 500,
    var warehouseCode: String = "DEMO-WH-MAIN",
    var subWarehouseCode: String = "DEMO-WH-SUB",
    var supplierCode: String = "DEMO-SUP",
    var shopCode: String = "WAVESSHOP",
    var channelCode: String = "DEMO-CH-EXPRESS",
    var destinationCountry: String = "CN",
    var destinationZone: String = "CN-110000",
    var defaultScenario: String = "steady",
    var heartbeatIntervalMs: Long = 60_000L,
    var stageSlaSeconds: Long = 120L,
    var invariantCheckIntervalMs: Long = 30_000L,
    var maxTrackedDocs: Int = 2_000,
)
