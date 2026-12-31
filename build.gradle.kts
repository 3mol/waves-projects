import org.graalvm.buildtools.gradle.dsl.GraalVMExtension
import org.gradle.api.plugins.JavaPlugin
import org.gradle.api.tasks.compile.JavaCompile
import org.gradle.api.tasks.testing.Test
import org.gradle.testing.jacoco.plugins.JacocoPluginExtension
import org.gradle.testing.jacoco.tasks.JacocoReport
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile
import org.springframework.boot.gradle.tasks.aot.ProcessAot

plugins {
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.spring) apply false
    alias(libs.plugins.kotlin.jpa) apply false
    alias(libs.plugins.spring.boot) apply false
    alias(libs.plugins.graalvm.native) apply false
}

val springBootBom = libs.spring.boot.dependencies
val springCloudBom = libs.spring.cloud.dependencies
val byteBuddyVersion = libs.versions.byteBuddy.get()
val jacocoVersion = libs.versions.jacoco.get()

val nativeServices = setOf(
    "waves-auth",
    "waves-base",
    "waves-trade",
    "waves-supply-chain",
    "waves-stats",
)
val enableNative = providers.gradleProperty("native").isPresent ||
    gradle.startParameter.taskNames.any {
        it.contains("native", ignoreCase = true) || it.contains("Aot")
    }
val nativeAotProfiles = providers.gradleProperty("nativeAotProfiles").orElse("db")
val nativeQuickBuild = providers.gradleProperty("nativeQuickBuild").map { it.toBoolean() }.orElse(false)
val nativeParallelism = providers.gradleProperty("nativeParallelism")
val nativeMaxHeap = providers.gradleProperty("nativeMaxHeap")
val requestedTestTags = providers.gradleProperty("testTags")
    .map { raw -> raw.split(",").map(String::trim).filter(String::isNotEmpty) }

subprojects {
    group = "cc.miaooo"
    version = "0.0.1-SNAPSHOT"

    plugins.withType<JavaPlugin> {
        tasks.withType<JavaCompile>().configureEach {
            options.release.set(21)
        }

        tasks.withType<KotlinCompile>().configureEach {
            compilerOptions {
                jvmTarget.set(JvmTarget.JVM_21)
            }
        }

        dependencies {
            add("implementation", platform(springBootBom))
            add("implementation", platform(springCloudBom))
            add("compileOnly", platform(springBootBom))
            add("compileOnly", platform(springCloudBom))
            add("testImplementation", platform(springBootBom))
            add("testImplementation", platform(springCloudBom))
            add("testCompileOnly", platform(springBootBom))
            add("testCompileOnly", platform(springCloudBom))
            add("testRuntimeOnly", platform(springBootBom))
            add("testRuntimeOnly", platform(springCloudBom))
            add("testRuntimeOnly", "org.junit.platform:junit-platform-launcher")
        }

        configurations.configureEach {
            resolutionStrategy.force(
                "net.bytebuddy:byte-buddy:$byteBuddyVersion",
                "net.bytebuddy:byte-buddy-agent:$byteBuddyVersion",
            )
        }

        tasks.withType<Test>().configureEach {
            useJUnitPlatform {
                val tags = requestedTestTags.orNull
                if (tags.isNullOrEmpty() && !project.hasProperty("includeIntegrationTests")) {
                    excludeTags("integration", "db-smoke")
                }
            }
            jvmArgs("-XX:+EnableDynamicAgentLoading")
        }
    }

    if (project.name in nativeServices && enableNative) {
        plugins.withId("org.springframework.boot") {
            apply(plugin = "org.graalvm.buildtools.native")

            tasks.withType<ProcessAot>().configureEach {
                jvmArgs("-Dspring.profiles.active=${nativeAotProfiles.get()}")
            }

            extensions.configure<GraalVMExtension> {
                toolchainDetection.set(false)
                testSupport.set(false)
                binaries {
                    named("main") {
                        imageName.set(project.name)
                        buildArgs.add("--no-fallback")
                        buildArgs.add(if (nativeQuickBuild.get()) "-Ob" else "-Os")
                        buildArgs.add("-H:+ReportExceptionStackTraces")
                        nativeParallelism.orNull?.takeIf { it.isNotBlank() }?.let {
                            buildArgs.add("--parallelism=$it")
                        }
                        nativeMaxHeap.orNull?.takeIf { it.isNotBlank() }?.let {
                            buildArgs.add("-J-Xmx$it")
                        }
                    }
                }
            }
        }
    }

    plugins.withId("jacoco") {
        extensions.configure<JacocoPluginExtension> {
            toolVersion = jacocoVersion
        }
        tasks.withType<JacocoReport>().configureEach {
            dependsOn(tasks.withType<Test>())
            reports {
                xml.required.set(true)
                csv.required.set(true)
                html.required.set(true)
            }
        }
    }
}
