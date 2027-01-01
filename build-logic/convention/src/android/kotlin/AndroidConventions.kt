import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.dsl.CommonExtension
import com.android.build.api.dsl.LibraryExtension
import org.gradle.api.JavaVersion
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.dependencies
import org.gradle.kotlin.dsl.getByType

// NOTE: written against AGP 9 with built-in Kotlin. Not compiled on the machine that wrote it
// (no access to Google's Maven); see docs/decisions.md D-001. CHECK AT BUILD.

internal object Sdk {
    const val MIN = 29
    const val COMPILE = 36 // CHECK AT BUILD: Play's target API requirement on the day of first upload
    const val TARGET = 36
}

internal fun Project.configureAndroidCommon(ext: CommonExtension) {
    ext.compileSdk = Sdk.COMPILE
    // -Pmecres.lintDependencies=true is set only for CI's legacy lint (docs/legacy-android-8-9.md): lint checks a
    // library against the library's own minSdk, so for that one run our libraries say Android 8.0 too. Never set for
    // builds or tests, which keep minSdk 29 in every library.
    ext.defaultConfig.minSdk = if (providers.gradleProperty("mecres.lintDependencies").orNull == "true") 26 else Sdk.MIN
    ext.compileOptions.sourceCompatibility = JavaVersion.VERSION_17
    ext.compileOptions.targetCompatibility = JavaVersion.VERSION_17
    ext.testOptions.unitTests.isIncludeAndroidResources = true
    // Print a one-line total per test task, so CI logs show that tests ran and how many (review 2026-12-19).
    tasks.withType(org.gradle.api.tasks.testing.Test::class.java).configureEach {
        val taskPath = path
        testLogging.exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        testLogging.events(org.gradle.api.tasks.testing.logging.TestLogEvent.FAILED)
        addTestOutputListener { _, out -> if (out.message.startsWith("RENDER CHECK")) println(out.message.trim()) }
        addTestListener(object : org.gradle.api.tasks.testing.TestListener {
            override fun beforeSuite(suite: org.gradle.api.tasks.testing.TestDescriptor) {}
            override fun beforeTest(testDescriptor: org.gradle.api.tasks.testing.TestDescriptor) {}
            override fun afterTest(testDescriptor: org.gradle.api.tasks.testing.TestDescriptor, result: org.gradle.api.tasks.testing.TestResult) {}
            override fun afterSuite(suite: org.gradle.api.tasks.testing.TestDescriptor, result: org.gradle.api.tasks.testing.TestResult) {
                if (suite.parent == null) println("TEST SUMMARY $taskPath: ${result.testCount} tests, ${result.failedTestCount} failed, ${result.skippedTestCount} skipped")
            }
        })
    }
    val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")
    dependencies {
        add("testImplementation", libs.findLibrary("junit4").get())
        add("testImplementation", libs.findLibrary("truth").get())
        add("testImplementation", libs.findLibrary("robolectric").get())
        add("testImplementation", libs.findLibrary("androidx-test-core").get())
        add("testImplementation", libs.findLibrary("kotlinx-coroutines-test").get())
        add("testImplementation", libs.findLibrary("turbine").get())
        add("testImplementation", libs.findLibrary("mockk").get())
    }
}

class AndroidApplicationConventionPlugin : Plugin<Project> {
    override fun apply(target: Project): Unit = with(target) {
        pluginManager.apply("com.android.application")
        pluginManager.apply("mecres.versioning")
        // Read on the project: inside configure {} "extensions" is the Android extension's own container.
        val versionName = project.extensions.extraProperties["mecresVersionName"] as String
        val versionCode = project.extensions.extraProperties["mecresVersionCode"] as Int
        extensions.configure<ApplicationExtension> {
            configureAndroidCommon(this)
            defaultConfig.targetSdk = Sdk.TARGET
            defaultConfig.versionName = versionName
            defaultConfig.versionCode = versionCode
            buildTypes.getByName("release") {
                isMinifyEnabled = true
                isShrinkResources = true
                proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            }
            buildFeatures.buildConfig = true
        }
    }
}

class AndroidLibraryConventionPlugin : Plugin<Project> {
    override fun apply(target: Project): Unit = with(target) {
        pluginManager.apply("com.android.library")
        extensions.configure<LibraryExtension> { configureAndroidCommon(this) }
    }
}

class AndroidComposeConventionPlugin : Plugin<Project> {
    override fun apply(target: Project): Unit = with(target) {
        pluginManager.apply("org.jetbrains.kotlin.plugin.compose")
        val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")
        val ext = extensions.getByType(CommonExtension::class.java)
        ext.buildFeatures.compose = true
        dependencies {
            val bom = libs.findLibrary("androidx-compose-bom").get()
            add("implementation", platform(bom))
            add("testImplementation", platform(bom))
            add("implementation", libs.findLibrary("androidx-compose-material3").get())
            add("implementation", libs.findLibrary("androidx-compose-ui-tooling-preview").get())
            add("debugImplementation", libs.findLibrary("androidx-compose-ui-tooling").get())
            add("testImplementation", libs.findLibrary("androidx-compose-ui-test").get())
            add("debugImplementation", libs.findLibrary("androidx-compose-ui-testManifest").get())
            add("testImplementation", libs.findLibrary("roborazzi").get())
            add("testImplementation", libs.findLibrary("roborazzi-compose").get())
        }
    }
}

class HiltConventionPlugin : Plugin<Project> {
    override fun apply(target: Project): Unit = with(target) {
        pluginManager.apply("com.google.devtools.ksp")
        pluginManager.apply("com.google.dagger.hilt.android")
        val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")
        dependencies {
            add("implementation", libs.findLibrary("hilt-android").get())
            add("ksp", libs.findLibrary("hilt-compiler").get())
        }
    }
}
