plugins {
    id("mecres.android.library")
    id("mecres.android.compose")
}
android { namespace = "com.mecres.core.testing" }
dependencies {
    api(project(":core:l10n"))
    api(libs.roborazzi)
    api(libs.robolectric)
}
