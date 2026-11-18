package cc.miaooo.waves.task.sheet

import org.slf4j.LoggerFactory
import org.springframework.beans.factory.SmartInitializingSingleton
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.ApplicationContext
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider
import org.springframework.core.type.filter.AnnotationTypeFilter
import org.springframework.stereotype.Component
import kotlin.reflect.KClass
import kotlin.reflect.full.findAnnotation
import kotlin.reflect.full.memberProperties

/**
 * `@SheetModel` 注册表：启动时扫描 basePackage 下所有带 [SheetModel] 的类，
 * 反射编译成 [TemplateDescriptor]。bean 变化 → 描述符变 → 模板变。
 *
 * - type 重复 → 后注册覆盖（启动日志可见）；
 * - 测试可调 [register] 手动补充（显式注册优先于扫描，用于覆盖同 type）。
 */
@Component
class SheetModelRegistry(
    private val applicationContext: ApplicationContext?,
    @Value("\${waves.task.sheet.scan-package:cc.miaooo.waves}") private val scanPackage: String,
) : SmartInitializingSingleton {

    private val log = LoggerFactory.getLogger(javaClass)

    private val descriptors = LinkedHashMap<String, TemplateDescriptor>()

    override fun afterSingletonsInstantiated() {
        val context = applicationContext ?: return
        val provider = ClassPathScanningCandidateComponentProvider(false).apply {
            addIncludeFilter(AnnotationTypeFilter(SheetModel::class.java))
        }
        val classLoader = context.classLoader
        provider.findCandidateComponents(scanPackage).forEach { bd ->
            runCatching { Class.forName(bd.beanClassName, false, classLoader).kotlin }
                .getOrNull()?.let { register(it) }
        }
        log.info("sheet model registry: {} descriptor(s) from scan package {}", descriptors.size, scanPackage)
    }

    /** 显式注册/覆盖一个模型（测试与编程接入用）。 */
    fun register(kClass: KClass<*>): TemplateDescriptor {
        val model = kClass.findAnnotation<SheetModel>()
            ?: error("类未标注 @SheetModel: ${kClass.qualifiedName}")
        val columns = kClass.memberProperties.mapNotNull { prop ->
            val field = prop.findAnnotation<SheetField>() ?: return@mapNotNull null
            ColumnDef(
                order = field.order,
                property = prop.name,
                header = field.header.ifEmpty { prop.name },
                required = field.required,
                dataType = field.dataType,
                example = field.example,
                dataSource = field.dataSource.ifEmpty { null },
                enumValues = enumValuesOf(prop.returnType.classifier as? KClass<*>),
                target = field.target.ifEmpty { prop.name },
                businessKey = field.businessKey,
                direction = field.direction,
            )
        }.sortedBy { it.order }
        check(columns.isNotEmpty()) { "@SheetModel ${model.type} 没有任何 @SheetField 列" }
        val descriptor = TemplateDescriptor(model.type, model.name, columns)
        descriptors[model.type] = descriptor
        return descriptor
    }

    fun all(): List<TemplateDescriptor> = descriptors.values.toList()

    fun get(type: String): TemplateDescriptor? = descriptors[type]

    /** 所有出现过的 dataSource path（白名单用）。 */
    fun dataSourcePaths(): Set<String> =
        descriptors.values.flatMap { d -> d.columns.mapNotNull { it.dataSource } }.toSet()

    @Suppress("UNCHECKED_CAST")
    private fun enumValuesOf(kClass: KClass<*>?): List<Pair<String, String>>? {
        if (kClass == null || !kClass.java.isEnum) return null
        val constants = (kClass.java.enumConstants as Array<out Enum<*>>)
        return constants.map { it.name to it.name }
    }
}
