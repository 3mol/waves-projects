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
    implementation(project(":waves-supply-chain:inventory"))
    implementation(project(":waves-supply-chain:purchase"))
    implementation(project(":waves-supply-chain:transfer"))
    implementation(project(":waves-supply-chain:logistics"))
    implementation(project(":waves-supply-chain:settlement"))
    implementation(libs.spring.cloud.starter.openfeign)
    implementation(libs.spring.boot.starter.data.redis)

    testImplementation(libs.spring.boot.starter.test)
    testImplementation(libs.h2)
}

tasks.named<BootJar>("bootJar") {
    archiveFileName.set("waves-supply-chain.jar")
}
