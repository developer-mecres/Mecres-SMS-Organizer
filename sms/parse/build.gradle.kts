plugins {
    id("mecres.jvm.library")
    alias(libs.plugins.kotlin.serialization)
}
dependencies {
    implementation(project(":core:common"))
    api(project(":sms:model"))
    api(project(":sms:otp"))
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.core)
}
