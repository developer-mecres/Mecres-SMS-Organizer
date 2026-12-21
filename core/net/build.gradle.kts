plugins { id("mecres.jvm.library") }
dependencies {
    api(libs.okhttp)
    api(libs.kotlinx.coroutines.core)
    testImplementation(libs.okhttp.mockwebserver)
}
