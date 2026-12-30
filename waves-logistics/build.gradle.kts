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

    api(libs.spring.boot.starter.web)
    api(libs.spring.boot.starter.data.jpa)
    api(libs.flyway.core)
    api(libs.flyway.database.postgresql)
    runtimeOnly(libs.postgresql)
    api(libs.spring.boot.starter.validation)
    api(libs.kotlin.reflect)
    api(libs.kotlin.stdlib)
    api(libs.jackson.module.kotlin)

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
