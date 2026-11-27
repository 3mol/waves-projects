package cc.miaooo.waves.task.handler

import cc.miaooo.waves.task.sheet.ImportBinding
import cc.miaooo.waves.task.sheet.SheetDataType
import cc.miaooo.waves.task.sheet.SheetField
import cc.miaooo.waves.task.sheet.SheetModel
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.math.BigDecimal

/**
 * goods.sku 导入的声明式定义（替代原手写 GoodsSkuImporter）：
 * 一个 `@SheetModel` bean + 一个 [ImportBinding]，parse/validate/execute 全部由
 * GenericRestImporter 按 descriptor 驱动。
 */
@SheetModel(type = "importer.goods.sku", name = "SKU 导入")
data class SkuSheetRow(
    @SheetField(order = 1, example = "SKU-RED-XL", businessKey = true)
    val skuCode: String,

    @SheetField(order = 2, example = "红色加厚 XL")
    val name: String,

    @SheetField(order = 3, example = "SPU-001", dataType = SheetDataType.DICT, dataSource = "/api/spu/options")
    val spuCode: String,

    @SheetField(order = 4, dataType = SheetDataType.NUMBER, example = "199.00")
    val price: BigDecimal,
)

/** goods 域的导入/导出绑定：save = POST /api/sku，list = GET /api/sku（字段映射用注解默认 target）。 */
@Configuration
class GoodsSheetConfig {

    @Bean
    fun skuImportBinding(): ImportBinding = ImportBinding(
        type = "importer.goods.sku",
        endpoint = ImportBinding.Endpoint(method = "POST", path = "/api/sku/single"),
        // 预检查走 goods 的批量校验接口（与保存共用同一套校验实现，规则不漂移）
        validateEndpoint = ImportBinding.Endpoint(method = "POST", path = "/api/sku/validate-batch"),
        requiredPermission = "goods:sku:write",
    )

    @Bean
    fun skuExportBinding(): cc.miaooo.waves.task.sheet.ExportBinding = cc.miaooo.waves.task.sheet.ExportBinding(
        type = "importer.goods.sku",
        listEndpoint = "/api/sku",
        requiredPermission = "goods:sku:read",
    )
}
