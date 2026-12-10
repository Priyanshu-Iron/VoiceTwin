plugins {
    alias(libs.plugins.voicetwin.android.library)
}

android {
    namespace = "com.voicetwin.audio"
}

dependencies {
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.serialization.json)
}
