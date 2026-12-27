pluginManagement {
    includeBuild("build-logic")
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven { url = uri("https://jitpack.io") }
    }
}

rootProject.name = "Agora"
include(":core:model", ":core:contracts", ":core:presentation", ":owu")
// The dedicated OWU client does not package on-device inference or shell runtimes.
if (!providers.gradleProperty("owuOnly").isPresent) {
    include(":app", ":data:database", ":provider:cloud")
}
