plugins {
    id("mecres.jvm.library")
    alias(libs.plugins.kotlin.serialization)
}
dependencies {
    implementation(libs.tink)
    implementation(libs.kotlinx.serialization.json)
    api(project(":core:net"))
    testImplementation(libs.kotlinx.serialization.json)
    testImplementation(libs.okhttp.mockwebserver)
}
