package cc.miaooo.waves.task.sheet

import cc.miaooo.waves.common.security.WavesAuthProperties
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient

/**
 * 声明式接入的统一入口：为 (descriptor, binding) 组合构造/缓存
 * [GenericRestImporter] 与 [GenericRestExporter]，供 executor 在
 * handlerRegistry 未命中时路由。
 */
@Component
class SheetFramework @Autowired constructor(
    private val modelRegistry: SheetModelRegistry,
    private val bindingRegistry: ImportBindingRegistry,
    private val exportBindingRegistry: ExportBindingRegistry,
    private val saveInvoker: RestSaveInvoker,
    private val objectMapper: com.fasterxml.jackson.databind.ObjectMapper,
    @Value("\${waves.task.save-invoker.base-url:http://localhost:8080}") private val baseUrl: String,
    private val authProperties: WavesAuthProperties? = null,
    private val restClientBuilder: RestClient.Builder? = null,
) {

    private val importers = HashMap<String, GenericRestImporter>()
    private val exporters = HashMap<String, cc.miaooo.waves.task.handler.Exporter>()

    @Synchronized
    fun importer(type: String): GenericRestImporter =
        importers.getOrPut(type) {
            val descriptor = modelRegistry.get(type)
                ?: error("SheetModel 未注册: $type")
            GenericRestImporter(descriptor, bindingRegistry.require(type), saveInvoker)
        }

    @Synchronized
    fun exporter(type: String): cc.miaooo.waves.task.handler.Exporter =
        exporters.getOrPut(type) {
            val binding = exportBindingRegistry.require(type)
            if (binding.sheets.isNotEmpty()) {
                val sheetDescriptors = binding.sheets.map { sheet ->
                    val descriptor = modelRegistry.get(sheet.modelType)
                        ?: error("SheetModel 未注册: ${sheet.modelType}")
                    descriptor to sheet
                }
                MultiSheetRestExporter(
                    sheetDescriptors = sheetDescriptors,
                    binding = binding,
                    objectMapper = objectMapper,
                    baseUrl = baseUrl,
                    authProperties = authProperties,
                    restClientBuilder = restClientBuilder,
                )
            } else {
                val descriptor = modelRegistry.get(type)
                    ?: error("SheetModel 未注册: $type")
                GenericRestExporter(
                    descriptor = descriptor,
                    binding = binding,
                    objectMapper = objectMapper,
                    baseUrl = baseUrl,
                    authProperties = authProperties,
                    restClientBuilder = restClientBuilder,
                )
            }
        }

    fun importableTypes(): List<String> =
        modelRegistry.all()
            .filter { d -> d.importColumns.isNotEmpty() }
            .map { it.type }
            .filter { bindingRegistry.get(it) != null }

    fun exportableTypes(): List<String> {
        val singleSheetTypes = modelRegistry.all()
            .filter { d -> d.columns.any { it.direction != Direction.IMPORT } }
            .map { it.type }
            .filter { exportBindingRegistry.get(it)?.sheets?.isEmpty() == true }
        val multiSheetTypes = exportBindingRegistry.all()
            .filter { it.sheets.isNotEmpty() }
            .map { it.type }
        return (singleSheetTypes + multiSheetTypes).distinct()
    }
}
