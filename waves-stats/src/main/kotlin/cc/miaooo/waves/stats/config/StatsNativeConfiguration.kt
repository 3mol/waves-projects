package cc.miaooo.waves.stats.config

import cc.miaooo.waves.common.security.BasePermissionProvider
import cc.miaooo.waves.stats.dto.StatsFulfillmentResponse
import cc.miaooo.waves.stats.dto.StatsInventoryValuationItem
import cc.miaooo.waves.stats.dto.StatsInventoryValuationResponse
import cc.miaooo.waves.stats.dto.StatsOverviewPreviousPeriod
import cc.miaooo.waves.stats.dto.StatsOverviewResponse
import cc.miaooo.waves.stats.dto.StatsRebuildRequest
import cc.miaooo.waves.stats.dto.StatsShopItem
import cc.miaooo.waves.stats.dto.StatsShopsResponse
import cc.miaooo.waves.stats.dto.StatsTopSkuItem
import cc.miaooo.waves.stats.dto.StatsTopSkusResponse
import cc.miaooo.waves.stats.dto.StatsTrendPoint
import cc.miaooo.waves.stats.dto.StatsTrendsResponse
import cc.miaooo.waves.stats.dto.StatsWarehouseValuation
import cc.miaooo.waves.stats.fact.CostMovementCategory
import cc.miaooo.waves.stats.fact.CostMovementFact
import cc.miaooo.waves.stats.fact.FreightExpenseFact
import cc.miaooo.waves.stats.fact.FulfillmentMilestoneFact
import cc.miaooo.waves.stats.fact.FulfillmentMilestoneType
import cc.miaooo.waves.stats.fact.InventorySnapshotAfter
import cc.miaooo.waves.stats.fact.ProcurementFact
import cc.miaooo.waves.stats.fact.ProcurementFactType
import cc.miaooo.waves.stats.fact.RevenueRecognizedFact
import cc.miaooo.waves.stats.fact.SalesOrderFact
import cc.miaooo.waves.stats.fact.SalesOrderItemFact
import cc.miaooo.waves.stats.fact.StatsFactEvent
import cc.miaooo.waves.stats.security.StatsPermission
import org.springframework.aot.hint.BindingReflectionHintsRegistrar
import org.springframework.aot.hint.RuntimeHints
import org.springframework.aot.hint.RuntimeHintsRegistrar
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.ImportRuntimeHints
import java.time.LocalDate

/**
 * `waves-stats` Native Image 适配配置：
 * - 通过 [BasePermissionProvider] 显式提供权限枚举，避免 Native 下依赖运行时 classpath 扫描；
 * - 通过 [StatsRuntimeHints] 注册权限枚举、`stats_fact_journal` 编解码事实模型及 Redis 缓存查询 DTO。
 */
@Configuration(proxyBeanMethods = false)
@ImportRuntimeHints(StatsRuntimeHints::class)
class StatsNativeConfiguration {

    @Bean
    fun statsPermissionProvider(): BasePermissionProvider =
        BasePermissionProvider { StatsPermission.entries }
}

class StatsRuntimeHints : RuntimeHintsRegistrar {

    override fun registerHints(hints: RuntimeHints, classLoader: ClassLoader?) {
        BindingReflectionHintsRegistrar().registerReflectionHints(
            hints.reflection(),
            StatsPermission::class.java,
            // StatsFactJournal JSON 编解码模型
            StatsFactEvent::class.java,
            SalesOrderFact::class.java,
            SalesOrderItemFact::class.java,
            RevenueRecognizedFact::class.java,
            CostMovementFact::class.java,
            CostMovementCategory::class.java,
            InventorySnapshotAfter::class.java,
            ProcurementFact::class.java,
            ProcurementFactType::class.java,
            FreightExpenseFact::class.java,
            FulfillmentMilestoneFact::class.java,
            FulfillmentMilestoneType::class.java,
            // Redis 读模型缓存 & 查询接口 DTO
            StatsOverviewPreviousPeriod::class.java,
            StatsOverviewResponse::class.java,
            StatsTrendPoint::class.java,
            StatsTrendsResponse::class.java,
            StatsShopItem::class.java,
            StatsShopsResponse::class.java,
            StatsTopSkuItem::class.java,
            StatsTopSkusResponse::class.java,
            StatsWarehouseValuation::class.java,
            StatsInventoryValuationItem::class.java,
            StatsInventoryValuationResponse::class.java,
            StatsFulfillmentResponse::class.java,
            StatsRebuildRequest::class.java,
        )
        // Hibernate MultiIdEntityLoaderArrayParam 会为 @Id 类型 LocalDate 反射创建 LocalDate[] 数组
        hints.reflection().registerType(Array<LocalDate>::class.java)
    }
}
