package cc.miaooo.waves.eventing.flyway

import org.flywaydb.core.Flyway
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.ObjectProvider
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationInitializer
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.ImportRuntimeHints
import org.springframework.core.NativeDetector
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import javax.sql.DataSource

/**
 * 统一从 `waves-eventing` classpath 自动迁移事件可靠性表（`outbox_event` / `dead_letter_event`），
 * 避免每个业务服务重复维护 DDL 脚本。
 *
 * 通过读取 `ObjectProvider<FlywayMigrationInitializer>.ifAvailable` 强制确保业务服务自身的
 * Flyway（`flyway_schema_history`）先执行完毕，再使用独立历史表
 * （`flyway_outbox_schema_history` / `flyway_dlt_schema_history`）与 `baselineVersion=0` 执行增量迁移。
 */
@AutoConfiguration(after = [FlywayAutoConfiguration::class])
@ConditionalOnClass(name = ["org.flywaydb.core.Flyway", "javax.sql.DataSource"])
@ConditionalOnProperty(name = ["waves.eventing.flyway.enabled"], havingValue = "true", matchIfMissing = true)
@ImportRuntimeHints(WavesEventingRuntimeHints::class)
class EventingFlywayAutoConfiguration {

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(Flyway::class, DataSource::class)
    @ConditionalOnBean(DataSource::class)
    class FlywayMigrationConfiguration {

        @Bean
        @ConditionalOnMissingBean
        @ConditionalOnProperty(name = ["waves.eventing.outbox.enabled"], havingValue = "true")
        fun outboxSchemaMigrator(
            dataSource: DataSource,
            serviceFlywayInitializer: ObjectProvider<FlywayMigrationInitializer>,
        ): OutboxSchemaMigrator {
            // 保证业务服务自身的 Flyway 先行执行，防止在空库抢跑触发 baseline 冲突
            serviceFlywayInitializer.ifAvailable
            return OutboxSchemaMigrator(dataSource).also { it.migrate() }
        }

        @Bean
        @ConditionalOnMissingBean
        @ConditionalOnProperty(name = ["waves.eventing.dlt.archive.enabled"], havingValue = "true")
        fun dltSchemaMigrator(
            dataSource: DataSource,
            serviceFlywayInitializer: ObjectProvider<FlywayMigrationInitializer>,
        ): DltSchemaMigrator {
            // 保证业务服务自身的 Flyway 先行执行，防止在空库抢跑触发 baseline 冲突
            serviceFlywayInitializer.ifAvailable
            return DltSchemaMigrator(dataSource).also { it.migrate() }
        }
    }
}

internal object NativeSafeFlywayLocations {

    fun <T> withLocations(
        classpathDir: String,
        knownScripts: List<String>,
        useTempFilesystem: Boolean = NativeDetector.inNativeImage(),
        classLoader: ClassLoader = NativeSafeFlywayLocations::class.java.classLoader,
        block: (String) -> T,
    ): T {
        if (!useTempFilesystem) {
            return block("classpath:$classpathDir")
        }
        // GraalVM Native Image 下 Flyway ClassPathScanner 暂不支持 resource:// 协议，
        // 将已打包进镜像的 SQL 资源提取到临时目录后以 filesystem: 方式执行，保持校验和与 SQL 语义一致。
        val tempDir: Path = Files.createTempDirectory("waves-eventing-flyway-")
        return try {
            knownScripts.forEach { script ->
                val resourcePath = "$classpathDir/$script"
                val stream = classLoader.getResourceAsStream(resourcePath)
                    ?: error("Missing Flyway migration resource: $resourcePath")
                stream.use { Files.copy(it, tempDir.resolve(script), StandardCopyOption.REPLACE_EXISTING) }
            }
            block("filesystem:${tempDir.toAbsolutePath()}")
        } finally {
            tempDir.toFile().deleteRecursively()
        }
    }
}

class OutboxSchemaMigrator(
    private val dataSource: DataSource,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun migrate(useTempFilesystem: Boolean = NativeDetector.inNativeImage()) {
        val result = NativeSafeFlywayLocations.withLocations(
            classpathDir = "db/migration/waves-eventing/outbox",
            knownScripts = listOf("V1__create_outbox_event.sql"),
            useTempFilesystem = useTempFilesystem,
        ) { location ->
            Flyway.configure()
                .dataSource(dataSource)
                .locations(location)
                .table("flyway_outbox_schema_history")
                .baselineOnMigrate(true)
                .baselineVersion("0")
                .validateOnMigrate(true)
                .load()
                .migrate()
        }
        log.info(
            "waves-eventing Outbox Flyway 迁移完成: executed={}, target={}",
            result.migrationsExecuted,
            result.targetSchemaVersion,
        )
    }
}

class DltSchemaMigrator(
    private val dataSource: DataSource,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun migrate(useTempFilesystem: Boolean = NativeDetector.inNativeImage()) {
        val result = NativeSafeFlywayLocations.withLocations(
            classpathDir = "db/migration/waves-eventing/dlt",
            knownScripts = listOf("V1__create_dead_letter_event.sql"),
            useTempFilesystem = useTempFilesystem,
        ) { location ->
            Flyway.configure()
                .dataSource(dataSource)
                .locations(location)
                .table("flyway_dlt_schema_history")
                .baselineOnMigrate(true)
                .baselineVersion("0")
                .validateOnMigrate(true)
                .load()
                .migrate()
        }
        log.info(
            "waves-eventing DLT Flyway 迁移完成: executed={}, target={}",
            result.migrationsExecuted,
            result.targetSchemaVersion,
        )
    }
}
