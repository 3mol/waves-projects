import org.gradle.api.plugins.JavaPlugin
import org.gradle.api.tasks.compile.JavaCompile
import org.gradle.api.tasks.testing.Test
import org.gradle.testing.jacoco.plugins.JacocoPluginExtension
import org.gradle.testing.jacoco.tasks.JacocoReport
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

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
                if (!project.hasProperty("includeIntegrationTests")) {
                    excludeTags("integration", "db-smoke")
                }
            }
            jvmArgs("-XX:+EnableDynamicAgentLoading")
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
