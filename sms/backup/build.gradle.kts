plugins {
    id("mecres.jvm.library")
    alias(libs.plugins.kotlin.serialization)
}
dependencies {
    implementation(libs.tink)
    implementation(libs.bouncycastle)
    implementation(libs.kotlinx.serialization.json)
    api(project(":core:net"))
    testImplementation(libs.okhttp.mockwebserver)
}
