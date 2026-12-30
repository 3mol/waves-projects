package cc.miaooo.waves.logistics.client

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.logistics.client.dto.CreateMultiPackageShipmentRequest
import cc.miaooo.waves.logistics.client.dto.CreateShipmentRequest
import cc.miaooo.waves.logistics.client.dto.MultiPackageShipmentClientResponse
import cc.miaooo.waves.logistics.client.dto.ShipmentClientResponse
import org.springframework.cloud.openfeign.FeignClient
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody

@FeignClient(name = "waves-logistics", url = "\${logistics.service.url:http://waves-supply-chain:8080}")
interface LogisticsFeignClient {

    @PostMapping("/api/shipment")
    fun createShipment(@RequestBody request: CreateShipmentRequest): ResponseDto<ShipmentClientResponse>

    @GetMapping("/api/shipment/by-package/{packageCode}")
    fun listByPackage(@PathVariable("packageCode") packageCode: String): ResponseDto<List<ShipmentClientResponse>>

    @PostMapping("/api/multi-package-shipment")
    fun createMultiPackageShipment(
        @RequestBody request: CreateMultiPackageShipmentRequest,
    ): ResponseDto<MultiPackageShipmentClientResponse>
}
