plugins {
    alias(libs.plugins.voicetwin.android.library)
    alias(libs.plugins.voicetwin.hilt)
}

android {
    namespace = "com.voicetwin.asr"
}

dependencies {
    api(project(":engine:api"))
    implementation(project(":core:native"))
    implementation(project(":core:models"))
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.javax.inject)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)

    androidTestImplementation(project(":core:audio"))
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.kotlinx.coroutines.test)
}
