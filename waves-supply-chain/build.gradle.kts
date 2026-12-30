import org.springframework.boot.gradle.tasks.aot.ProcessAot
import org.springframework.boot.gradle.tasks.bundling.BootJar

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.spring)
    alias(libs.plugins.spring.boot)
    alias(libs.plugins.graalvm.native)
    jacoco
}

dependencies {
    implementation(project(":waves-common"))
    implementation(project(":waves-logging-starter"))
    implementation(project(":waves-eventing"))
    implementation(project(":waves-inventory"))
    implementation(project(":waves-purchase"))
    implementation(project(":waves-transfer"))
    implementation(project(":waves-logistics"))
    implementation(project(":waves-settlement"))
    implementation(libs.spring.cloud.starter.openfeign)

    testImplementation(libs.spring.boot.starter.test)
    testImplementation(libs.h2)
}

val nativeAotProfiles = providers.gradleProperty("nativeAotProfiles").orElse("db")
val nativeQuickBuild = providers.gradleProperty("nativeQuickBuild").map { it.toBoolean() }.orElse(false)
val nativeParallelism = providers.gradleProperty("nativeParallelism")
val nativeMaxHeap = providers.gradleProperty("nativeMaxHeap")

tasks.named<BootJar>("bootJar") {
    archiveFileName.set("waves-supply-chain.jar")
}

tasks.named<ProcessAot>("processAot") {
    jvmArgs("-Dspring.profiles.active=${nativeAotProfiles.get()}")
}

graalvmNative {
    toolchainDetection.set(false)
    testSupport.set(false)
    binaries {
        named("main") {
            imageName.set("waves-supply-chain")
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
