plugins {
    id("mecres.android.library")
    id("mecres.hilt")
}
android { namespace = "com.mecres.smsorganizer.telephony" }
dependencies {
    api(project(":sms:model"))
    implementation(project(":sms:mms"))
    implementation(project(":core:common"))
    implementation(project(":sms:parse"))
    implementation(project(":sms:otp"))
    implementation(project(":sms:scam"))
    implementation(project(":sms:data"))
    api(project(":sms:backup"))
    implementation(project(":sms:finance"))
    implementation(project(":sms:reminders"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.work.ktx)
    implementation(libs.hilt.work)
    testImplementation(libs.androidx.work.testing)
}
