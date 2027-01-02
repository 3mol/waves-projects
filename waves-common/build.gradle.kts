plugins {
    `java-library`
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.spring)
    jacoco
}

dependencies {
    api(libs.spring.boot.starter)
    api(libs.spring.boot.starter.validation)
    api(libs.spring.boot.starter.actuator)
    api(libs.micrometer.registry.prometheus)
    api(libs.micrometer.tracing.bridge.otel)
    api(libs.opentelemetry.exporter.otlp)
    api(libs.jakarta.persistence.api)
    api(libs.spring.data.commons)
    api(libs.kotlin.reflect)
    api(libs.kotlin.stdlib)
    api(libs.jackson.module.kotlin)

    compileOnly(libs.spring.web)
    compileOnly(libs.spring.webmvc)
    compileOnly(libs.jakarta.servlet.api)
    compileOnly(libs.spring.boot.autoconfigure)
    compileOnly(libs.feign.core)
    compileOnly(libs.spring.orm)
    compileOnly(libs.spring.boot.starter.data.redis)

    testImplementation(libs.spring.boot.starter.test)
    testImplementation(libs.spring.boot.starter.web)
    testImplementation(libs.feign.core)
    testImplementation(libs.spring.orm)
    testImplementation(libs.spring.boot.starter.data.redis)
}
