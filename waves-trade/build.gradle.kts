import org.springframework.boot.gradle.tasks.bundling.BootJar

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.spring)
    alias(libs.plugins.spring.boot)
    jacoco
}

dependencies {
    implementation(project(":waves-common"))
    implementation(project(":waves-logging-starter"))
    implementation(project(":waves-eventing"))
    implementation(project(":waves-goods"))
    implementation(project(":waves-order"))
    implementation(libs.spring.cloud.starter.openfeign)

    testImplementation(libs.spring.boot.starter.test)
    testImplementation(libs.h2)
}

tasks.named<BootJar>("bootJar") {
    archiveFileName.set("waves-trade.jar")
}
