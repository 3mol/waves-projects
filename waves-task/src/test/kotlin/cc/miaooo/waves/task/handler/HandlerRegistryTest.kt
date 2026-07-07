package cc.miaooo.waves.task.handler

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.io.InputStream
import java.io.OutputStream

class HandlerRegistryTest {

    @Test
    fun `lookup importer by type`() {
        val a = stubImporter("goods.sku")
        val b = stubImporter("goods.spu")
        val registry = HandlerRegistry(listOf(a, b), emptyList(), emptyList())

        assertThat(registry.importer<String>("goods.sku")).isSameAs(a)
        assertThat(registry.importer<String>("goods.spu")).isSameAs(b)
    }

    @Test
    fun `missing importer throws`() {
        val registry = HandlerRegistry(emptyList(), emptyList(), emptyList())
        assertThatThrownBy { registry.importer<String>("nope") }
            .hasMessageContaining("Importer not registered: nope")
    }

    @Test
    fun `duplicate type last wins`() {
        // associateBy 后写覆盖前写；实战中启动期应主动校验 type 不重复。
        val first = stubImporter("x")
        val second = stubImporter("x")
        val registry = HandlerRegistry(listOf(first, second), emptyList(), emptyList())
        assertThat(registry.importer<String>("x")).isSameAs(second)
    }

    @Test
    fun `exporter and background job indexed separately`() {
        val exporter = stubExporter("inventory.snapshot")
        val job = stubJob("nightly.settlement")
        val registry = HandlerRegistry(emptyList(), listOf(exporter), listOf(job))

        assertThat(registry.exporter("inventory.snapshot")).isSameAs(exporter)
        assertThat(registry.job("nightly.settlement")).isSameAs(job)
    }

    private fun stubImporter(type: String) = object : Importer<String> {
        override val type: String = type
        override fun parse(stream: InputStream): List<String> = emptyList()
        override fun validate(rows: List<String>): List<Violation> = emptyList()
        override fun execute(item: String): ImportRowResult = ImportRowResult.Success(item)
    }

    private fun stubExporter(type: String) = object : Exporter {
        override val type: String = type
        override fun query(params: Map<String, String>): List<Any> = emptyList()
        override fun render(rows: List<Any>, out: OutputStream) = Unit
    }

    private fun stubJob(type: String) = object : BackgroundJob {
        override val type: String = type
        override fun run(params: Map<String, String>): JobResult = JobResult(ok = true)
    }
}
