plugins {
    `java-library`
    alias(libs.plugins.kotlin.jvm)
    jacoco
}

dependencies {
    api(project(":waves-common"))
    api(libs.slf4j.api)
    api(libs.kotlin.reflect)
    api(libs.kotlin.stdlib)

    testImplementation(libs.spring.boot.starter.test)
}
