plugins {
    id("mecres.jvm.library")
    alias(libs.plugins.kotlin.serialization)
}
dependencies {
    api(project(":sms:model"))
    api(project(":sms:otp"))
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.core)
}
