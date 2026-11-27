package cc.miaooo.waves.task.sheet

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest

/**
 * 上下文冒烟：@SheetModel 类路径扫描 → descriptor 生成 → SheetFramework 组装
 * GenericRestImporter（含 goods.sku 绑定）。
 */
@SpringBootTest(
    properties = [
        "spring.autoconfigure.exclude=" +
            "org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration," +
            "org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration," +
            "org.springframework.boot.autoconfigure.data.jpa.JpaRepositoriesAutoConfiguration," +
            "org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration",
        "waves.auth.permission-report.enabled=false",
    ]
)
class SheetFrameworkContextTest {

    @Autowired lateinit var modelRegistry: SheetModelRegistry
    @Autowired lateinit var sheetFramework: SheetFramework

    @Test
    fun `scan discovers goods sku model`() {
        val descriptor = modelRegistry.get("importer.goods.sku")

        assertThat(descriptor).isNotNull
        assertThat(descriptor!!.name).isEqualTo("SKU 导入")
        assertThat(descriptor.columns.map { it.header })
            .containsExactly("skuCode", "name", "spuCode", "price")
        assertThat(descriptor.columns.first { it.property == "price" }.dataType)
            .isEqualTo(SheetDataType.NUMBER)
    }

    @Test
    fun `framework builds importer for bound type`() {
        val importer = sheetFramework.importer("importer.goods.sku")

        assertThat(importer).isInstanceOf(GenericRestImporter::class.java)
        assertThat(importer.headerNames())
            .containsExactly("skuCode", "name", "spuCode", "price", "失败原因")
    }

    @Test
    fun `importable types only include bound descriptors`() {
        assertThat(sheetFramework.importableTypes()).contains("importer.goods.sku")
    }
}
