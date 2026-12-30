package cc.miaooo.waves.settlement.client

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.settlement.client.dto.CreateSettlementItemRequest
import cc.miaooo.waves.settlement.client.dto.SettlementItemClientResponse
import org.springframework.cloud.openfeign.FeignClient
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody

@FeignClient(name = "waves-settlement", url = "\${settlement.service.url:http://waves-supply-chain:8080}")
interface SettlementFeignClient {

    @PostMapping("/api/settlement-item")
    fun createItem(@RequestBody request: CreateSettlementItemRequest): ResponseDto<SettlementItemClientResponse>
}
