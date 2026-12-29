package com.mecres.smsorganizer

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.google.common.truth.Truth.assertWithMessage
import com.mecres.core.designsystem.MecresTheme
import com.mecres.core.ui.LocalStrings
import com.mecres.smsorganizer.data.DbState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode

/**
 * The recovery choices for unreadable kept data, on popular sizes at normal and largest font, English and Arabic:
 * "Start fresh and restore a backup" is fully on screen, and in its dialog the OK button stays in view (owner rule:
 * the primary action is always visible). With -Proborazzi.test.record=true the run also writes pictures of the dialog.
 */
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RunWith(RobolectricTestRunner::class)
class KeepDataRenderingTest {
    @get:Rule val compose = createEmptyComposeRule()

    private data class Cfg(val name: String, val w: Int, val h: Int, val font: Float, val lang: String) {
        val qualifiers get() = "$lang-${if (lang == "ar") "ldrtl" else "ldltr"}-w${w}dp-h${h}dp-notnight"
        override fun toString() = "$name ${w}x$h font$font $lang"
    }

    private val configs = buildList {
        for ((n, w, h) in listOf(Triple("small phone", 360, 640), Triple("Pixel 8/9", 412, 915), Triple("phone landscape", 780, 360),
            Triple("foldable open", 673, 841), Triple("tablet landscape", 1280, 800))) {
            for (f in listOf(1.0f, 2.0f)) for (l in listOf("en", "ar")) add(Cfg(n, w, h, f, l))
        }
    }

    @Test fun restoreChoiceAndItsDialogFit() {
        val problems = mutableListOf<String>()
        for (c in configs) {
            RuntimeEnvironment.setQualifiers(c.qualifiers)
            RuntimeEnvironment.setFontScale(c.font)
            ActivityScenario.launch(ComponentActivity::class.java).use { sc ->
                sc.onActivity { a ->
                    val strings = ResourceStrings(a)
                    a.setContent {
                        CompositionLocalProvider(LocalStrings provides strings) {
                            MecresTheme(dark = false) {
                                Surface(color = MaterialTheme.colorScheme.background) {
                                    Box(Modifier.fillMaxSize()) { RemindersScreen(OrganizerState(DbState.KeyLost), { _, _ -> }, {}, {}, {}, {}, onRestoreBackup = {}) }
                                }
                            }
                        }
                    }
                }
                compose.waitForIdle()
                runCatching {
                    val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
                    val button = compose.onNodeWithTag("db_restore").fetchSemanticsNode().boundsInRoot
                    if (button.width <= 0f || button.left < root.left - 1f || button.right > root.right + 1f || button.bottom > root.bottom + 1f) {
                        problems += "$c: restore button off screen ($button in $root)"
                    }
                    compose.onNodeWithTag("db_restore").performClick()
                    compose.waitForIdle()
                    // The dialog is its own window: "displayed" means inside that window, not scrolled or pushed out.
                    runCatching { compose.onNodeWithTag("db_restore_confirm").assertIsDisplayed() }.onFailure { problems += "$c: OK not in view" }
                    runCatching { compose.onNodeWithTag("db_restore_cancel").assertIsDisplayed() }.onFailure { problems += "$c: Cancel not in view" }
                }.onFailure { problems += "$c: ${it.message?.lines()?.firstOrNull()}" }
                runCatching {
                    captureScreenRoboImage("build/outputs/roborazzi/keep-data/${c.name.replace(' ', '_')}__${c.w}x${c.h}__font${c.font}__${c.lang}.png")
                }
            }
        }
        assertWithMessage("rendering problems").that(problems).isEmpty()
    }
}
