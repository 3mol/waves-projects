package cc.miaooo.waves.inventory.service

import cc.miaooo.waves.common.enum.LogicalStockMode
import cc.miaooo.waves.inventory.dto.CrossPoolOverlapWarning
import cc.miaooo.waves.inventory.entity.ShopInventoryRule
import cc.miaooo.waves.inventory.entity.Warehouse
import com.fasterxml.jackson.core.type.TypeReference
import com.fasterxml.jackson.databind.ObjectMapper
import org.springframework.stereotype.Component

data class WarehouseScope(
    val scopeKey: String,
    val warehouses: List<Warehouse>,
)

@Component
class WarehouseScopeResolver(
    private val objectMapper: ObjectMapper = ObjectMapper(),
) {

    fun resolveScope(
        warehouseCodes: List<String>,
        warehouseRegions: List<String>,
        allWarehouses: List<Warehouse>,
    ): WarehouseScope {
        val enabledWarehouses = allWarehouses.filter { it.status == ENABLED_WAREHOUSE_STATUS }
        val normalizedCodes = warehouseCodes.map { it.trim() }.filter { it.isNotEmpty() }.distinct().sorted()
        val normalizedRegions = warehouseRegions.map { it.trim().uppercase() }.filter { it.isNotEmpty() }.distinct().sorted()

        return when {
            normalizedCodes.isNotEmpty() -> {
                val codeSet = normalizedCodes.toSet()
                WarehouseScope(
                    scopeKey = "WH:${normalizedCodes.joinToString(",")}",
                    warehouses = enabledWarehouses.filter { it.code in codeSet },
                )
            }
            normalizedRegions.isNotEmpty() -> {
                val regionSet = normalizedRegions.toSet()
                WarehouseScope(
                    scopeKey = "REGION:${normalizedRegions.joinToString(",")}",
                    warehouses = enabledWarehouses.filter { it.regionCode?.trim()?.uppercase() in regionSet },
                )
            }
            else -> WarehouseScope(
                scopeKey = GLOBAL_SCOPE_KEY,
                warehouses = enabledWarehouses,
            )
        }
    }

    fun resolveScopeForRule(
        rule: ShopInventoryRule?,
        allWarehouses: List<Warehouse>,
    ): WarehouseScope {
        if (rule == null) {
            return resolveScope(emptyList(), emptyList(), allWarehouses)
        }
        return resolveScope(
            parseList(rule.warehouseCodesJson),
            parseList(rule.warehouseRegionsJson),
            allWarehouses,
        )
    }

    fun detectCrossPoolOverlaps(
        rules: List<ShopInventoryRule>,
        allWarehouses: List<Warehouse>,
    ): List<CrossPoolOverlapWarning> {
        val activeLogicalRules = rules.filter {
            it.logicalStockMode == LogicalStockMode.EXCLUSIVE || it.logicalStockMode == LogicalStockMode.SHARED_POOL
        }
        if (activeLogicalRules.size < 2) return emptyList()

        val pools = activeLogicalRules
            .map { rule -> rule.shopCode to resolveScopeForRule(rule, allWarehouses) }
            .groupBy { (_, scope) -> scope.scopeKey }
            .entries
            .sortedBy { it.key }
            .map { (scopeKey, entries) ->
                val shopCodes = entries.map { it.first }.distinct().sorted()
                val warehouseCodes = entries.first().second.warehouses.map { it.code }.toSet()
                Triple(scopeKey, shopCodes, warehouseCodes)
            }

        val warnings = mutableListOf<CrossPoolOverlapWarning>()
        for (i in 0 until pools.size) {
            for (j in i + 1 until pools.size) {
                val overlap = pools[i].third.intersect(pools[j].third).sorted()
                if (overlap.isNotEmpty()) {
                    warnings.add(
                        CrossPoolOverlapWarning(
                            scopeKeyA = pools[i].first,
                            shopCodesA = pools[i].second,
                            scopeKeyB = pools[j].first,
                            shopCodesB = pools[j].second,
                            overlappingWarehouseCodes = overlap,
                        ),
                    )
                }
            }
        }
        return warnings
    }

    private fun parseList(json: String): List<String> =
        if (json.isBlank()) emptyList() else objectMapper.readValue(json, STRING_LIST_TYPE)

    companion object {
        const val GLOBAL_SCOPE_KEY = "GLOBAL"
        private const val ENABLED_WAREHOUSE_STATUS = 1
        private val STRING_LIST_TYPE = object : TypeReference<List<String>>() {}
    }
}
