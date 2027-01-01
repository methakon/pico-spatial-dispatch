pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
        google()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.PREFER_SETTINGS)
    repositories {
        mavenCentral()
        google()
    }
}

rootProject.name = "pico-spatial-dispatch"
include(":core")

// Opt into the PICO OS 6 Android app module once vendor Maven repositories are
// configured via `pico-cli project configure`.
if (providers.gradleProperty("includePicoAndroid").orNull == "true") {
    include(":android:app")
}
