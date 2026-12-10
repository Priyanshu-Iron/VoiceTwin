plugins {
    alias(libs.plugins.voicetwin.jvm.library)
}

dependencies {
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.serialization.json)
}
