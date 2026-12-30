pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // NewPipe Extractor + nanojson werden über JitPack verteilt
        maven(url = "https://jitpack.io")
    }
}

rootProject.name = "HuPlayTV"
include(":app")
