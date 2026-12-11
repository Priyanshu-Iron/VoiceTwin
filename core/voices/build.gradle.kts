plugins {
    alias(libs.plugins.voicetwin.android.library)
    alias(libs.plugins.voicetwin.hilt)
    alias(libs.plugins.room)
}

android {
    namespace = "com.voicetwin.voices"
}

room {
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    api(project(":engine:api"))
    implementation(project(":core:audio"))
    implementation(project(":text"))
    implementation(libs.room.runtime)
    ksp(libs.room.compiler)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.javax.inject)

    androidTestImplementation(libs.room.testing)
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.kotlinx.coroutines.test)
}
