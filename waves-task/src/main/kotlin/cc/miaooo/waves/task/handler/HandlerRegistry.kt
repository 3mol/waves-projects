package cc.miaooo.waves.task.handler

import org.springframework.stereotype.Component

/**
 * 按 [Importer.type] / [Exporter.type] / [BackgroundJob.type] 路由到具体 handler bean。
 *
 * 启动时收集所有 handler bean 建 type 索引；type 重复或缺失由启动报错暴露。
 * 业务 handler 在自身服务实现并通过 Feign 暴露时（未来），registry 改为收集 Feign 客户端。
 */
@Component
class HandlerRegistry(
    importers: List<Importer<*>>,
    exporters: List<Exporter>,
    jobs: List<BackgroundJob>,
) {

    private val importerByType: Map<String, Importer<*>> = importers.associateBy { it.type }
    private val exporterByType: Map<String, Exporter> = exporters.associateBy { it.type }
    private val jobByType: Map<String, BackgroundJob> = jobs.associateBy { it.type }

    @Suppress("UNCHECKED_CAST")
    fun <T> importer(type: String): Importer<T> =
        importerOrNull<T>(type) ?: error("Importer not registered: $type")

    @Suppress("UNCHECKED_CAST")
    fun <T> importerOrNull(type: String): Importer<T>? = importerByType[type] as? Importer<T>

    fun exporter(type: String): Exporter =
        exporterOrNull(type) ?: error("Exporter not registered: $type")

    fun exporterOrNull(type: String): Exporter? = exporterByType[type]

    fun job(type: String): BackgroundJob =
        jobByType[type] ?: error("BackgroundJob not registered: $type")
}
