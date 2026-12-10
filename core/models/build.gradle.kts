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
    implementation(libs.okhttp)
    implementation(libs.commons.compress)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
}
