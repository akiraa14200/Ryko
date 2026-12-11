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
