// Google's official Maven Central mirror comes first: repo.maven.apache.org rate-limits shared CI
// runners (HTTP 429), and Gradle does not fall back to the next repository on such errors.
val mavenCentralMirror = "https://maven-central.storage-download.googleapis.com/maven2/"

pluginManagement {
    repositories {
        google()
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        maven(mavenCentralMirror)
        mavenCentral()
    }
}

rootProject.name = "StanAudio"

include(":app")
include(":engine")
include(":core:model")
