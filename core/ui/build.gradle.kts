plugins {
    id("mecres.android.library")
    id("mecres.android.compose")
}
android { namespace = "com.mecres.core.ui" }
dependencies {
    api(project(":core:designsystem"))
    api(project(":core:common"))
    api(project(":core:telemetry"))
    implementation(project(":core:l10n"))
    implementation(libs.androidx.compose.material3.adaptive)
    implementation(libs.androidx.compose.material.icons)
}
