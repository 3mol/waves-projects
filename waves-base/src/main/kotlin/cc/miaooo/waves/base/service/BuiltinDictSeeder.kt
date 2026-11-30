package cc.miaooo.waves.base.service

import cc.miaooo.waves.base.entity.DictItem
import cc.miaooo.waves.base.entity.DictType
import cc.miaooo.waves.base.repository.DictItemRepository
import cc.miaooo.waves.base.repository.DictTypeRepository
import org.springframework.boot.ApplicationArguments
import org.springframework.boot.ApplicationRunner
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component

@Component
@Profile("in-memory")
class BuiltinDictSeeder(
    private val dictTypeRepository: DictTypeRepository,
    private val dictItemRepository: DictItemRepository,
) : ApplicationRunner {

    override fun run(args: ApplicationArguments?) {
        seedAll()
    }

    fun seedAll() {
        val types = listOf(
            Triple("COUNTRY_CODE", "国家/地区二字码", "ISO 3166-1 alpha-2 国家或地区二字编码"),
            Triple("WAREHOUSE_REGION", "仓库区域", "用于海外仓归属与店铺可售库存按区域聚合的仓组编码"),
            Triple("CURRENCY", "币种", "ISO 4217 常用结算与采购币种"),
            Triple("COST_ITEM_TYPE", "费用与成本项类型", "采购附加费用与物流成本核算分类"),
        )
        types.forEach { (code, name, desc) ->
            if (!dictTypeRepository.existsByCode(code)) {
                dictTypeRepository.save(
                    DictType().apply {
                        this.code = code
                        this.name = name
                        this.description = desc
                        this.builtIn = true
                        this.status = 1
                    },
                )
            }
        }

        val items = listOf(
            SeedItem("COUNTRY_CODE", "CN", "中国", 10),
            SeedItem("COUNTRY_CODE", "US", "美国", 20),
            SeedItem("COUNTRY_CODE", "GB", "英国", 30),
            SeedItem("COUNTRY_CODE", "DE", "德国", 40),
            SeedItem("COUNTRY_CODE", "FR", "法国", 50),
            SeedItem("COUNTRY_CODE", "CA", "加拿大", 60),
            SeedItem("COUNTRY_CODE", "AU", "澳大利亚", 70),
            SeedItem("COUNTRY_CODE", "JP", "日本", 80),
            SeedItem("COUNTRY_CODE", "SG", "新加坡", 90),

            SeedItem("WAREHOUSE_REGION", "CN", "中国区", 10),
            SeedItem("WAREHOUSE_REGION", "NA", "北美区", 20),
            SeedItem("WAREHOUSE_REGION", "EU", "欧洲区", 30),
            SeedItem("WAREHOUSE_REGION", "APAC", "亚太区", 40),

            SeedItem("CURRENCY", "USD", "美元 (USD)", 10),
            SeedItem("CURRENCY", "EUR", "欧元 (EUR)", 20),
            SeedItem("CURRENCY", "GBP", "英镑 (GBP)", 30),
            SeedItem("CURRENCY", "CNY", "人民币 (CNY)", 40),
            SeedItem("CURRENCY", "JPY", "日元 (JPY)", 50),
            SeedItem("CURRENCY", "CAD", "加元 (CAD)", 60),
            SeedItem("CURRENCY", "AUD", "澳元 (AUD)", 70),

            SeedItem("COST_ITEM_TYPE", "GOODS_COST", "商品货款", 10),
            SeedItem("COST_ITEM_TYPE", "FREIGHT", "头程/物流运费", 20),
            SeedItem("COST_ITEM_TYPE", "CUSTOMS_DUTY", "关税与清关费", 30),
            SeedItem("COST_ITEM_TYPE", "INSURANCE", "货运保险费", 40),
            SeedItem("COST_ITEM_TYPE", "OTHER", "其他杂费", 50),
        )
        items.forEach { item ->
            if (!dictItemRepository.existsByDictTypeCodeAndItemCode(item.typeCode, item.itemCode)) {
                dictItemRepository.save(
                    DictItem().apply {
                        dictTypeCode = item.typeCode
                        itemCode = item.itemCode
                        itemLabel = item.itemLabel
                        sortOrder = item.sortOrder
                        status = 1
                    },
                )
            }
        }
    }

    private data class SeedItem(
        val typeCode: String,
        val itemCode: String,
        val itemLabel: String,
        val sortOrder: Int,
    )
}
