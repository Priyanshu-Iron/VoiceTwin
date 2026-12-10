plugins {
    alias(libs.plugins.voicetwin.android.library)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.voicetwin.models"
}

dependencies {
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.javax.inject)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
