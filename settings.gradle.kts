pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.PREFER_PROJECT)
    repositories {
        google()  // must come first
        mavenCentral()
        maven { url = uri("https://jitpack.io") }
    }
}

rootProject.name = "Orais"
include(":app")
