plugins {
    id("mecres.android.library")
    id("mecres.android.compose")
}
android { namespace = "com.mecres.smsorganizer.onboarding" }
dependencies {
    implementation(project(":core:ui"))
    implementation(project(":core:l10n"))
    implementation(project(":sms:model"))
    implementation(project(":core:common"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.viewModelCompose)
    implementation(libs.androidx.lifecycle.runtimeCompose)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.androidx.compose.material.icons)
}
