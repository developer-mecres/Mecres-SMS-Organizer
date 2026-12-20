package com.mecres.smsorganizer.screenshots

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import androidx.compose.runtime.CompositionLocalProvider
import androidx.test.core.app.ApplicationProvider
import com.mecres.core.designsystem.MecresTheme
import com.mecres.core.ui.LocalStrings
import com.mecres.smsorganizer.ResourceStrings
import com.mecres.core.testing.ScreenshotConfig
import com.mecres.core.testing.ScreenshotMatrix
import com.mecres.smsorganizer.onboarding.OnboardingWelcome
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode

/**
 * Screenshot + accessibility matrix (handoff S6). PR CI runs ScreenshotMatrix.pullRequest(); nightly sets
 * -Pmecres.screenshots=full to run ScreenshotMatrix.full(). Add one test class like this for every screen.
 */
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RunWith(ParameterizedRobolectricTestRunner::class)
class OnboardingScreenshotTest(private val config: ScreenshotConfig) {
    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun params(): List<Array<Any>> = ScreenshotMatrix.forBuild(System.getProperty("mecres.screenshots")).map { arrayOf(it) }
    }

    @get:Rule val compose = createComposeRule()

    @Test fun welcome() {
        RuntimeEnvironment.setQualifiers(config.qualifiers)
        RuntimeEnvironment.setFontScale(config.fontScale)
        // Real translated strings (before the review this showed key names such as "app_name").
        val strings = ResourceStrings(ApplicationProvider.getApplicationContext())
        compose.setContent {
            CompositionLocalProvider(LocalStrings provides strings) {
                MecresTheme(dark = config.dark) { OnboardingWelcome(onGetStarted = {}, onLanguage = {}, onPrivacyPolicy = {}) }
            }
        }
        compose.onRoot().captureRoboImage("screenshots/${config.fileName("welcome")}")
    }
}
