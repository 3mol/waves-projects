package cc.miaooo.waves.task.sheet

import org.springframework.stereotype.Component

/**
 * 声明式接入的统一入口：为一个 (descriptor, binding) 组合构造/缓存
 * [GenericRestImporter]，供 ImportExecutor 在 handlerRegistry 未命中时路由。
 */
@Component
class SheetFramework(
    private val modelRegistry: SheetModelRegistry,
    private val bindingRegistry: ImportBindingRegistry,
    private val saveInvoker: RestSaveInvoker,
) {

    private val importers = HashMap<String, GenericRestImporter>()

    @Synchronized
    fun importer(type: String): GenericRestImporter =
        importers.getOrPut(type) {
            val descriptor = modelRegistry.get(type)
                ?: error("SheetModel 未注册: $type")
            GenericRestImporter(descriptor, bindingRegistry.require(type), saveInvoker)
        }

    fun importableTypes(): List<String> =
        modelRegistry.all()
            .filter { d -> d.importColumns.isNotEmpty() }
            .map { it.type }
            .filter { bindingRegistry.get(it) != null }
}
