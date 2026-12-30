plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.spring)
}

dependencies {
    implementation(project(":waves-common"))
    implementation(libs.kotlin.reflect)
    implementation(libs.kotlin.stdlib)
    implementation(libs.jackson.module.kotlin)

    testImplementation(libs.spring.boot.starter.web)
    testImplementation(libs.spring.boot.starter.test)
    testImplementation(libs.awaitility)
    testImplementation(libs.postgresql)
    testImplementation(libs.kafka.clients)
}

val testTags = providers.gradleProperty("testTags")
    .map { raw -> raw.split(",").map(String::trim).filter(String::isNotEmpty) }

tasks.named<Test>("test") {
    useJUnitPlatform {
        val tags = testTags.orNull
        if (!tags.isNullOrEmpty()) {
            includeTags(*tags.toTypedArray())
        } else if (!project.hasProperty("includeIntegrationTests")) {
            excludeTags("integration", "db-smoke")
        }
    }
    System.getProperties().forEach { (key, value) ->
        val k = key.toString()
        if (k == "use.gateway" ||
            k == "gateway.url" ||
            k.startsWith("smoke.") ||
            k.startsWith("pg.") ||
            k.startsWith("kafka.") ||
            k.endsWith(".url")
        ) {
            systemProperty(k, value.toString())
        }
    }
}
