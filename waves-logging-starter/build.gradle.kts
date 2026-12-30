plugins {
    `java-library`
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.spring)
    jacoco
}

dependencies {
    api(libs.spring.boot.starter)
    api(libs.spring.boot.autoconfigure)
    api(libs.kotlin.reflect)
    api(libs.kotlin.stdlib)
    api(libs.jackson.module.kotlin)

    compileOnly(libs.spring.web)
    compileOnly(libs.spring.webmvc)
    compileOnly(libs.jakarta.servlet.api)
    compileOnly(libs.spring.kafka)

    testImplementation(libs.spring.boot.starter.test)
    testImplementation(libs.spring.boot.starter.web)
    testImplementation(libs.spring.boot.starter.validation)
    testImplementation(libs.spring.kafka)
    testImplementation(libs.spring.kafka.test)
    testImplementation(libs.awaitility)
}
