package cc.miaooo.waves.purchase.controller

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.purchase.dto.PurchaseSummaryAnalysis
import cc.miaooo.waves.purchase.dto.SkuPurchaseAnalysis
import cc.miaooo.waves.purchase.dto.SupplierPurchaseAnalysis
import cc.miaooo.waves.purchase.security.PurchasePermission
import cc.miaooo.waves.purchase.security.RequirePermission
import cc.miaooo.waves.purchase.service.PurchaseAnalysisService
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/purchase-analysis")
@RequirePermission(PurchasePermission.ORDER_READ)
class PurchaseAnalysisController(private val purchaseAnalysisService: PurchaseAnalysisService) {

    @GetMapping("/by-supplier")
    fun bySupplier(): ResponseDto<List<SupplierPurchaseAnalysis>> {
        return ResponseDto.success(purchaseAnalysisService.analyzeBySupplier())
    }

    @GetMapping("/by-sku")
    fun bySku(): ResponseDto<List<SkuPurchaseAnalysis>> {
        return ResponseDto.success(purchaseAnalysisService.analyzeBySku())
    }

    @GetMapping("/summary")
    fun summary(): ResponseDto<PurchaseSummaryAnalysis> {
        return ResponseDto.success(purchaseAnalysisService.summary())
    }
}
