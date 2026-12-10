plugins {
    alias(libs.plugins.voicetwin.android.library)
}

android {
    namespace = "com.voicetwin.safety"
}

dependencies {
    api(project(":engine:api"))

    testImplementation(libs.junit)
}
