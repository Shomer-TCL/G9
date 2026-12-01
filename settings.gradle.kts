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
    }
}

rootProject.name = "g9"

// The Nine suite's core and the gallery kit shared with TG9, copied in from nine-core
// (github.com/NineTailsFlip/nine-core at 4c5b265) so this repo builds on its own. The :update
// module is left out: this build installs from its own releases and needs no internet access.
include(":core")
project(":core").projectDir = file("nine-core/core")
include(":kit")
project(":kit").projectDir = file("nine-core/kit")

include(":app")
