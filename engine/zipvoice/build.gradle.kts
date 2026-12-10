plugins {
    alias(libs.plugins.voicetwin.android.library)
}

android {
    namespace = "com.voicetwin.engine.zipvoice"
}

dependencies {
    api(project(":engine:api"))
    implementation(project(":text"))
    implementation(project(":core:audio"))
    implementation(project(":core:native"))
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)

    androidTestImplementation(project(":asr"))
    androidTestImplementation(project(":safety"))
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.kotlinx.coroutines.test)
}
