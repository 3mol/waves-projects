plugins {
    `java-library`
    alias(libs.plugins.kotlin.jvm)
    jacoco
}

dependencies {
    api(project(":waves-common"))
    api(libs.spring.cloud.starter.openfeign)
    api(libs.kotlin.reflect)
    api(libs.kotlin.stdlib)

    testImplementation(libs.spring.boot.starter.test)
    testImplementation(libs.jackson.datatype.jsr310)
}
