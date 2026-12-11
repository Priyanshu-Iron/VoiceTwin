plugins {
    alias(libs.plugins.voicetwin.android.library)
}

android {
    namespace = "com.voicetwin.nativelib"
}

dependencies {
    api(libs.sherpa.onnx.static)
    api(libs.onnxruntime.android)
    implementation(libs.javax.inject)

    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.test.runner)
}
