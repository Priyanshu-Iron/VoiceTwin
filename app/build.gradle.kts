plugins {
    alias(libs.plugins.voicetwin.android.application)
    alias(libs.plugins.voicetwin.hilt)
}

android {
    namespace = "com.voicetwin"
    defaultConfig {
        applicationId = "com.voicetwin"
        versionCode = 1
        versionName = "0.1.0"
    }
}

dependencies {
    implementation(project(":engine:api"))
    implementation(project(":core:native"))
    implementation(project(":core:models"))
    implementation(project(":core:audio"))
    implementation(project(":asr"))
    implementation(project(":safety"))
    implementation(project(":core:voices"))
    implementation(project(":engine:zipvoice"))
    implementation(project(":engine:indicf5"))
    implementation(project(":text"))
    implementation(project(":bench"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)

    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.room.runtime)
    debugImplementation(libs.compose.ui.test.manifest)
}
