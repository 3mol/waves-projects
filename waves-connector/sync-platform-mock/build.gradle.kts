plugins {
    `java-library`
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.spring)
    jacoco
}

dependencies {
    api(project(":waves-connector:sync-spi"))
    implementation(project(":waves-common"))
    implementation(libs.spring.boot)
    implementation(libs.spring.context)
    implementation(libs.kotlin.reflect)
    implementation(libs.kotlin.stdlib)

    testImplementation(libs.spring.boot.starter.test)
}
