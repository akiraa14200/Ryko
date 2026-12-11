pluginManagement {
    repositories {
        // Resolve Gradle plugin marker artifacts from their canonical repository first.
        gradlePluginPortal()
        google()
        mavenCentral()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "Ryko"
include(":app", ":anisync-social")

// Build Yōkai in its own Gradle build so its version catalogs, convention plugins,
// Kotlin/AGP versions and SQLDelight configuration stay isolated from Ryko.
includeBuild("vendor/Yokai") {
    dependencySubstitution {
        substitute(module("com.ryko.vendor:yokai-source-api")).using(project(":source:api"))
        substitute(module("com.ryko.vendor:yokai-data")).using(project(":data"))
        substitute(module("com.ryko.vendor:yokai-runtime")).using(project(":embedded:runtime"))
        substitute(module("com.ryko.vendor:yokai-host-api")).using(project(":embedded:host-api"))
        substitute(module("com.ryko.vendor:yokai-presentation-core")).using(project(":presentation:core"))
    }
}
