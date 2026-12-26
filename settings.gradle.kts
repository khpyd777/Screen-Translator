pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS); repositories { google(); mavenCentral() } }
rootProject.name = "ScreenTranslator"
include(":app")

// Build the pinned Glasmio source with the local fused press-light correction.
// The Git submodule is fixed at upstream v0.1.7; no moving branch is used.
includeBuild("vendor/Glasmio")
