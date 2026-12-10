plugins {
    alias(libs.plugins.voicetwin.android.library)
}

android {
    namespace = "com.voicetwin.safety"
}

dependencies {
    api(project(":engine:api"))
    implementation(project(":core:audio"))
    implementation(project(":core:native"))

    testImplementation(libs.junit)

    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.test.runner)
}
