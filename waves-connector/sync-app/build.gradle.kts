import org.springframework.boot.gradle.tasks.bundling.BootJar

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.spring)
    alias(libs.plugins.kotlin.jpa)
    alias(libs.plugins.spring.boot)
    jacoco
}

dependencies {
    implementation(project(":waves-common"))
    implementation(project(":waves-logging-starter"))
    implementation(project(":waves-eventing"))
    implementation(project(":waves-connector:sync-spi"))
    implementation(project(":waves-connector:sync-platform-medusa"))
    implementation(project(":waves-connector:sync-platform-mock"))
    implementation(project(":waves-connector:sync-platform-amazon"))

    implementation(libs.spring.boot.starter.web)
    implementation(libs.spring.boot.starter.data.jpa)
    implementation(libs.spring.boot.starter.data.redis)
    implementation(libs.spring.boot.starter.validation)
    implementation(libs.flyway.core)
    implementation(libs.flyway.database.postgresql)
    runtimeOnly(libs.postgresql)
    implementation(libs.kotlin.reflect)
    implementation(libs.kotlin.stdlib)
    implementation(libs.jackson.module.kotlin)

    testImplementation(libs.h2)
    testImplementation(libs.spring.boot.starter.test)
}

tasks.named<BootJar>("bootJar") {
    archiveFileName.set("waves-connector.jar")
}
