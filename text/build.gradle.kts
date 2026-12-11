plugins {
    alias(libs.plugins.voicetwin.jvm.library)
}

dependencies {
    api(project(":engine:api"))
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.serialization.json)
}
