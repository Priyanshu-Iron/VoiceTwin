pluginManagement {
    includeBuild("build-logic")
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
        // sherpa-onnx AAR vendored by tools/fetch_sherpa_aar.py (SHA-256 pinned)
        maven { url = uri("third_party/m2") }
    }
}

rootProject.name = "VoiceTwin"

include(":app")
include(":engine:api")
include(":core:native")
include(":core:models")
include(":core:audio")
include(":asr")
include(":safety")
include(":core:voices")
include(":text")
include(":engine:zipvoice")
include(":engine:indicf5")
include(":bench")
