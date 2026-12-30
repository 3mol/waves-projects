plugins {
    `java-library`
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.spring)
    jacoco
}

dependencies {
    api(project(":waves-common"))
    api(libs.spring.kafka)
    api(libs.spring.boot.autoconfigure)
    api(libs.kotlin.reflect)
    api(libs.kotlin.stdlib)
    api(libs.jackson.module.kotlin)

    compileOnly(libs.spring.jdbc)
    compileOnly(libs.flyway.core)
    compileOnly(libs.spring.web)
    compileOnly(libs.spring.webmvc)
    compileOnly(libs.jakarta.servlet.api)

    testImplementation(libs.spring.boot.starter.test)
    testImplementation(libs.spring.boot.starter.jdbc)
    testImplementation(libs.spring.boot.starter.web)
    testImplementation(libs.flyway.core)
    testImplementation(libs.h2)
}
