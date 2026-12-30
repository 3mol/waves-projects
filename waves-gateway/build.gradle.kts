import org.springframework.boot.gradle.tasks.bundling.BootJar

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.spring)
    alias(libs.plugins.spring.boot)
    jacoco
}

dependencies {
    implementation(project(":waves-common"))

    implementation(libs.spring.boot.starter.webflux)
    implementation(libs.spring.cloud.starter.gateway)
    implementation(libs.reactor.core.micrometer)
    implementation(libs.context.propagation)
    implementation(libs.spring.boot.starter.data.redis.reactive)
    implementation(libs.spring.boot.starter.validation)
    implementation(libs.kotlin.reflect)
    implementation(libs.kotlin.stdlib)
    implementation(libs.jackson.module.kotlin)

    testImplementation(libs.spring.boot.starter.test)
    testImplementation(libs.reactor.test)
}

tasks.named<BootJar>("bootJar") {
    archiveFileName.set("waves-gateway.jar")
}
