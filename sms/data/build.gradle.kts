plugins {
    id("mecres.android.library")
    id("mecres.hilt")
    alias(libs.plugins.room)
}
android { namespace = "com.mecres.smsorganizer.data" }
room { schemaDirectory("$projectDir/schemas") }
dependencies {
    api(project(":sms:model"))
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.sqlcipher.android)
    testImplementation(libs.androidx.room.testing)
}
