pluginManagement {
    repositories {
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
        maven { setUrl("https://www.jitpack.io") }
        mavenLocal()
    }
}
include(":app")
include(":wear")

// The cross-device sync library lives in the sibling `fossify-sync` project. A composite build lets
// the app depend on org.fossify.sync:protocol during development; CI/release will consume the
// published artifact instead. Override the location with -PfossifySyncDir=/path if it moves.
val fossifySyncDir = providers.gradleProperty("fossifySyncDir").orNull ?: "../fossify-sync"
if (file(fossifySyncDir).resolve("settings.gradle.kts").exists()) {
    includeBuild(fossifySyncDir)
}
