plugins {
    `java-library`
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.spring)
    alias(libs.plugins.kotlin.jpa)
    jacoco
}

dependencies {
    api(project(":waves-common"))
    api(project(":waves-logging-starter"))
    api(project(":waves-eventing"))
    implementation(project(":clients:goods-client"))
    implementation(project(":clients:inventory-client"))
    implementation(project(":clients:base-client"))

    api(libs.spring.boot.starter.web)
    api(libs.spring.boot.starter.data.jpa)
    api(libs.flyway.core)
    api(libs.flyway.database.postgresql)
    runtimeOnly(libs.postgresql)
    api(libs.spring.boot.starter.validation)
    implementation(libs.spring.cloud.starter.openfeign)
    implementation(libs.feign.micrometer)
    api(libs.kotlin.reflect)
    api(libs.kotlin.stdlib)
    api(libs.jackson.module.kotlin)

    testImplementation(libs.h2)
    testImplementation(libs.spring.boot.starter.test)
}

tasks.named<Jar>("jar") {
    exclude(
        "application.properties",
        "application-*.properties",
        "application.yml",
        "application-*.yml",
    )
}
