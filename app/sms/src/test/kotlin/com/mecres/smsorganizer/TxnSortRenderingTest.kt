package com.mecres.smsorganizer

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.google.common.truth.Truth.assertWithMessage
import com.mecres.core.common.Money
import com.mecres.core.designsystem.MecresTheme
import com.mecres.core.ui.LocalStrings
import com.mecres.core.ui.OverflowReporter
import java.util.Collections
import org.junit.After
import com.mecres.smsorganizer.finance.Account
import com.mecres.smsorganizer.finance.AccountType
import com.mecres.smsorganizer.finance.Direction
import com.mecres.smsorganizer.finance.FinanceOverview
import com.mecres.smsorganizer.finance.RangeKind
import com.mecres.smsorganizer.finance.Txn
import com.mecres.smsorganizer.finance.TxnOrder
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Test
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode

/**
 * The sort menu on popular screen sizes, at normal and largest font size, left to right and right to left (Arabic):
 * the three dots sit at the top corner on the reading side's end and are fully on screen, every choice is shown and
 * no choice's text had to be cut (the self-healing text reports a cut, as in RenderingMatrixTest; wrapping to a
 * second line at large font sizes is allowed). With -Proborazzi.test.record=true the run also writes pictures of the open menu.
 */
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RunWith(RobolectricTestRunner::class)
class TxnSortRenderingTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val reports = Collections.synchronizedList(mutableListOf<String>())
    private val previousReporter = OverflowReporter.report

    @After fun restore() { OverflowReporter.report = previousReporter }

    private data class Cfg(val name: String, val w: Int, val h: Int, val font: Float, val lang: String) {
        val rtl get() = lang == "ar"
        val qualifiers get() = "$lang-${if (rtl) "ldrtl" else "ldltr"}-w${w}dp-h${h}dp-notnight"
        override fun toString() = "$name ${w}x$h font$font $lang"
    }

    private val configs = buildList {
        for ((n, w, h) in listOf(Triple("small phone", 360, 640), Triple("Pixel 8/9", 412, 915), Triple("phone landscape", 780, 360),
            Triple("foldable open", 673, 841), Triple("tablet landscape", 1280, 800))) {
            for (f in listOf(1.0f, 2.0f)) for (l in listOf("en", "ar")) add(Cfg(n, w, h, f, l))
        }
    }

    private val now = System.currentTimeMillis()
    private val finance = FinanceState(
        FinanceOverview.compute(listOf(Account(1, "Bank", AccountType.SAVINGS, "1234", "USD", "US")), emptyList()),
        (1L..12L).map { Txn(it, 1, now - it * 3_600_000L, Money(it * 1_234, "USD"), if (it % 3 == 0L) Direction.IN else Direction.OUT, "Shop number $it") },
        mapOf(1L to "Bank ··1234"),
    )

    private fun each(screen: String, overflow: String, before: () -> Unit, content: @Composable () -> Unit) {
        val problems = mutableListOf<String>()
        for (c in configs) {
            RuntimeEnvironment.setQualifiers(c.qualifiers)
            RuntimeEnvironment.setFontScale(c.font)
            reports.clear()
            OverflowReporter.report = { key -> reports += key }
            ActivityScenario.launch(ComponentActivity::class.java).use { sc ->
                sc.onActivity { a ->
                    val strings = ResourceStrings(a)
                    a.setContent {
                        CompositionLocalProvider(LocalStrings provides strings) {
                            MecresTheme(dark = false) { Surface(color = MaterialTheme.colorScheme.background) { Box(Modifier.fillMaxSize()) { content() } } }
                        }
                    }
                }
                compose.waitForIdle()
                runCatching {
                    before()
                    val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
                    val dots = compose.onNodeWithTag(overflow).fetchSemanticsNode().boundsInRoot
                    if (dots.left < root.left - 1f || dots.right > root.right + 1f || dots.top < root.top - 1f) problems += "$screen $c: three dots off screen ($dots)"
                    // The top corner at the end of the reading direction: right in English, left in Arabic.
                    val atEnd = if (c.rtl) dots.left - root.left < root.width / 4 else root.right - dots.right < root.width / 4
                    if (!atEnd || dots.top > root.height / 4) problems += "$screen $c: three dots not in the top ${if (c.rtl) "left" else "right"} corner ($dots in $root)"
                    compose.onNodeWithTag(overflow).performClick()
                    compose.waitForIdle()
                    for (o in TxnOrder.entries) {
                        val label = compose.onNodeWithTag("sort_label_${o.name}", useUnmergedTree = true).fetchSemanticsNode()
                        if (label.boundsInRoot.width <= 0f) problems += "$screen $c: ${o.name} not shown"
                    }
                    compose.waitForIdle()
                    if (reports.isNotEmpty()) problems += "$screen $c: text had to be cut: $reports"
                }.onFailure { problems += "$screen $c: ${it.message?.lines()?.firstOrNull()}" }
                runCatching {
                    // The whole screen, so the open menu (its own window) is in the picture.
                    captureScreenRoboImage("build/outputs/roborazzi/sort/${screen}__${c.name.replace(' ', '_')}__${c.w}x${c.h}__font${c.font}__${c.lang}.png")
                }
            }
        }
        assertWithMessage("rendering problems").that(problems).isEmpty()
    }

    @Test fun recentTransactionsMenu() = each("recent", "finance_overflow", before = {
        compose.onNodeWithTag("fin_txns").performClick()
        compose.waitForIdle()
    }) { FinanceScreen(OrganizerState(finance = finance), {}, {}, {}) }

    @Test fun accountMenu() = each("account", "account_overflow", before = {}) {
        AccountScreen(1, finance, RangeKind.ALL_TIME, {}, {}, {}, today = LocalDate.now(ZoneOffset.UTC), zone = ZoneOffset.UTC)
    }
}
