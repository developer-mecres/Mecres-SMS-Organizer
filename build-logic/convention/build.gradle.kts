import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    `kotlin-dsl`
}

group = "com.mecres.buildlogic"

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
kotlin { compilerOptions { jvmTarget = JvmTarget.JVM_17 } }

// Android convention plugins need the Android Gradle Plugin, which needs Google's Maven.
// With -Pmecres.jvmOnly=true they are left out so the JVM modules build without it.
val jvmOnly = providers.gradleProperty("mecres.jvmOnly").orNull == "true"
if (!jvmOnly) {
    sourceSets["main"].kotlin.srcDir("src/android/kotlin")
}

dependencies {
    implementation(libs.kotlin.gradlePlugin)
    if (!jvmOnly) {
        // implementation, not compileOnly: no module declares these plugins with a version, so build-logic is
        // what puts them on the build classpath.
        implementation(libs.android.gradlePlugin)
        implementation(libs.compose.gradlePlugin)
        implementation(libs.ksp.gradlePlugin)
        implementation(libs.hilt.gradlePlugin)
    }
    testImplementation(libs.junit4)
    testImplementation(libs.truth)
}

gradlePlugin {
    plugins {
        register("jvmLibrary") {
            id = "mecres.jvm.library"
            implementationClass = "JvmLibraryConventionPlugin"
        }
        register("versioning") {
            id = "mecres.versioning"
            implementationClass = "VersioningConventionPlugin"
        }
        if (!jvmOnly) {
            register("androidApplication") {
                id = "mecres.android.application"
                implementationClass = "AndroidApplicationConventionPlugin"
            }
            register("androidLibrary") {
                id = "mecres.android.library"
                implementationClass = "AndroidLibraryConventionPlugin"
            }
            register("androidCompose") {
                id = "mecres.android.compose"
                implementationClass = "AndroidComposeConventionPlugin"
            }
            register("hilt") {
                id = "mecres.hilt"
                implementationClass = "HiltConventionPlugin"
            }
        }
    }
}
