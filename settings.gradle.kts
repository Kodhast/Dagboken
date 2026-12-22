pluginManagement {
    repositories {
        google()
        // Googles spegel av Maven Central först: Central svarar ofta 429 i CI. Central ligger kvar sist,
        // för versioner som spegeln inte har än.
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        // Det delade UI-biblioteket android-ui (skill android-gradle-logic, "GitHub Packages (android-ui)").
        maven("https://maven.pkg.github.com/Kodhast/android-ui") {
            name = "androidUi"
            credentials {
                username = providers.environmentVariable("GPR_USER")
                    .orElse(providers.environmentVariable("GITHUB_ACTOR")).orNull
                password = providers.environmentVariable("GPR_TOKEN")
                    .orElse(providers.environmentVariable("GITHUB_TOKEN")).orNull
            }
            content { includeGroup("se.kodhast.ui") }
        }
        mavenCentral()
    }
}

rootProject.name = "Dagboken"
include(":core", ":app")
