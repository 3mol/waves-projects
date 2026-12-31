pluginManagement {
    repositories {
        val mirror = System.getenv("WAVES_MAVEN_MIRROR")?.trim().orEmpty()
        if (mirror.isNotEmpty()) {
            maven { url = uri(mirror) }
        }
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.PREFER_SETTINGS)
    repositories {
        val mirror = System.getenv("WAVES_MAVEN_MIRROR")?.trim().orEmpty()
        if (mirror.isNotEmpty()) {
            maven { url = uri(mirror) }
        }
        mavenCentral()
    }
}

rootProject.name = "waves-projects"

include(
    ":waves-common",
    ":waves-logging-starter",
    ":waves-eventing",
    ":clients:base-client",
    ":clients:goods-client",
    ":clients:inventory-client",
    ":clients:logistics-client",
    ":clients:settlement-client",
    ":waves-auth",
    ":waves-base",
    ":waves-trade",
    ":waves-trade:goods",
    ":waves-trade:order",
    ":waves-supply-chain",
    ":waves-supply-chain:inventory",
    ":waves-supply-chain:purchase",
    ":waves-supply-chain:transfer",
    ":waves-supply-chain:logistics",
    ":waves-supply-chain:settlement",
    ":waves-connector:sync-spi",
    ":waves-connector:sync-platform-medusa",
    ":waves-connector:sync-platform-mock",
    ":waves-connector:sync-platform-amazon",
    ":waves-connector:sync-app",
    ":waves-stats",
    ":waves-task",
    ":waves-gateway",
    ":waves-demo",
    ":waves-test",
)
