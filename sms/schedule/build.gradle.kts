plugins {
    id("mecres.jvm.library")
    alias(libs.plugins.kotlin.serialization)
}
dependencies {
    api(project(":core:common"))
    implementation(libs.kotlinx.serialization.json)
    api(libs.kotlinx.coroutines.core)
}
