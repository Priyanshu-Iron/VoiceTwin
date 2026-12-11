plugins {
    alias(libs.plugins.voicetwin.jvm.library)
    alias(libs.plugins.kotlin.serialization)
}

dependencies {
    api(project(":engine:api"))
    implementation(libs.kotlinx.serialization.json)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
