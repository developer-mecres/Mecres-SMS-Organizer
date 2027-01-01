package com.mecres.smsorganizer

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import com.google.common.truth.Truth.assertWithMessage
import com.mecres.core.common.NavigationKind
import com.mecres.core.common.WindowLayout
import com.mecres.core.designsystem.MecresTheme
import com.mecres.core.l10n.AppLanguages
import com.mecres.core.ui.AdaptiveScaffold
import com.mecres.core.ui.HelpAndSupportScreen
import com.mecres.core.ui.LocalStrings
import com.mecres.core.ui.NavDestination
import com.mecres.core.ui.OverflowReporter
import com.mecres.core.ui.PermissionRowState
import com.mecres.core.ui.PermissionRowUi
import com.mecres.core.ui.PermissionsScreen
import com.mecres.smsorganizer.messages.MessagesScreen
import com.mecres.smsorganizer.messages.MessagesUiState
import com.mecres.smsorganizer.model.AppSettings
import com.mecres.smsorganizer.model.Category
import com.mecres.smsorganizer.model.MessageFilter
import com.mecres.smsorganizer.model.MessageId
import com.mecres.smsorganizer.model.MessageKind
import com.mecres.smsorganizer.model.MessageSummary
import com.mecres.smsorganizer.onboarding.OnboardingCantWorkYet
import com.mecres.smsorganizer.onboarding.OnboardingWelcome
import com.mecres.smsorganizer.settings.SettingsScreen
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode
import java.util.Collections

/**
 * Review 2026-12-19, rendering on popular screen sizes. Every main screen, with the real translated strings,
 * on phones (small, common, large, landscape), foldables and tablets, at normal and largest font size, in
 * English, German (long words), Tamil (long script) and Arabic (right to left); and every other app language
 * (120 in all) once on the smallest phone at normal font size. Checks, not just pictures:
 * the main buttons are on screen, nothing that can be tapped sits outside the screen, the navigation matches
 * the width, and at normal font size no text had to be cut (self-healing reports nothing).
 * With -Proborazzi.test.record=true the same run writes the pictures (CI uploads them).
 *
 * One test per screen loops over every configuration with a fresh activity each time (a parameterized
 * Robolectric runner was silently skipped by the Android unit-test task on CI). All problems are collected
 * and reported together, and the log prints how many configurations each screen passed.
 */
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RunWith(RobolectricTestRunner::class)
class RenderingMatrixTest {
    data class Config(val name: String, val w: Int, val h: Int, val font: Float, val lang: String) {
        private val language get() = AppLanguages.byTag(lang)!!
        val rtl get() = language.isRtl
        val qualifiers get() = "${language.resourceQualifier.ifEmpty { "en" }}-${if (rtl) "ldrtl" else "ldltr"}-w${w}dp-h${h}dp-notnight"
        override fun toString() = "$name ${w}x$h font$font $lang"
    }

    companion object {
        /** Popular sizes of the last three years (from the approved mockup's device table), in dp. */
        private val sizes = listOf(
            Triple("small phone", 360, 640), Triple("Galaxy A/S", 360, 780), Triple("Pixel 8/9", 412, 915),
            Triple("large phone", 430, 932), Triple("phone landscape", 780, 360), Triple("foldable open", 673, 841),
            Triple("tablet portrait", 800, 1280), Triple("tablet landscape", 1280, 800), Triple("large tablet", 1366, 1024),
        )
        private val focused = setOf("small phone", "phone landscape", "tablet portrait")

        val configs: List<Config> = buildList {
            for ((n, w, h) in sizes) for (f in listOf(1.0f, 2.0f)) {
                add(Config(n, w, h, f, "en"))
                if (n in focused) for (l in listOf("de", "ta", "ar")) add(Config(n, w, h, f, l))
            }
            // All 120 languages (Dec 30 2026): every other language once, on the smallest phone at normal font size,
            // where long words and tall scripts are most likely to be cut.
            for (l in AppLanguages.all.map { it.tag } - setOf("en", "de", "ta", "ar")) add(Config("small phone", 360, 640, 1.0f, l))
        }
    }

    @get:Rule val compose = createEmptyComposeRule()
    private val reports = Collections.synchronizedList(mutableListOf<String>())
    private val previousReporter = OverflowReporter.report
    private val problems = mutableListOf<String>()
    private lateinit var c: Config

    @After fun restore() { OverflowReporter.report = previousReporter }

    /** Renders [content] in every configuration, runs [checks] on each, then fails once with every problem found. */
    private fun each(screen: String, content: @Composable () -> Unit, checks: () -> Unit = {}) {
        var passed = 0
        for (config in configs) {
            c = config
            RuntimeEnvironment.setQualifiers(c.qualifiers)
            RuntimeEnvironment.setFontScale(c.font)
            reports.clear()
            OverflowReporter.report = { key -> reports += key }
            val before = problems.size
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
                    checkTappablesOnScreen(screen)
                    checks()
                    if (c.font == 1.0f && reports.isNotEmpty()) problems += "$screen $c: text had to be cut: $reports"
                }.onFailure { problems += "$screen $c: ${it.message?.lines()?.firstOrNull()}" }
                runCatching { compose.onRoot().captureRoboImage("build/outputs/roborazzi/rendering/${screen}__${c.name.replace(' ', '_')}__${c.w}x${c.h}__font${c.font}__${c.lang}.png") }
            }
            if (problems.size == before) passed++
        }
        println("RENDER CHECK $screen: $passed of ${configs.size} configurations passed")
        assertWithMessage("rendering problems").that(problems).isEmpty()
    }

    /** Nothing that can be tapped may start or end outside the screen's width (cut-off buttons, RTL mirroring bugs). */
    private fun checkTappablesOnScreen(screen: String) {
        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
        val tappable = compose.onAllNodesWithAction().fetchSemanticsNodes()
        for (n in tappable) {
            val b = n.boundsInRoot
            if (b.width <= 0f || b.height <= 0f) continue // scrolled out of view
            val label = n.config.getOrNull(SemanticsProperties.TestTag) ?: n.config.getOrNull(SemanticsProperties.Text)?.joinToString() ?: "?"
            if (!(b.left >= root.left - 1f && b.right <= root.right + 1f)) problems += "$screen $c: '$label' is outside the screen ($b, screen width ${root.width})"
        }
    }

    private fun androidx.compose.ui.test.junit4.ComposeTestRule.onAllNodesWithAction() =
        onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick), useUnmergedTree = false)

    @Test fun welcome() = each("welcome", { OnboardingWelcome(onGetStarted = {}, onLanguage = {}, onPrivacyPolicy = {}, logo = { MecresBrandMark() }) }) {
        compose.onNodeWithTag("get_started").assertIsDisplayed()
        compose.onNodeWithTag("privacy_link").assertIsDisplayed()
    }

    @Test fun permissions() {
        val rows = listOf(
            PermissionRowUi("default_sms", "perm_default_sms", "perm_default_sms_why", true, PermissionRowState.Allow),
            PermissionRowUi("notifications", "perm_notif", "perm_notif_why", true, PermissionRowState.Done),
            PermissionRowUi("contacts", "perm_contacts", "perm_contacts_why", true, PermissionRowState.Allow),
            PermissionRowUi("overlay", "perm_overlay", "perm_overlay_why", false, PermissionRowState.Allow),
            PermissionRowUi("unrestricted_battery", "perm_battery", "perm_battery_why", false, PermissionRowState.Allow),
            PermissionRowUi("xiaomi_autostart", "perm_autostart", "perm_autostart_why", false, PermissionRowState.ConfirmTurnedOn, selfConfirmed = true),
        )
        each("permissions", {
            val s = LocalStrings.current
            PermissionsScreen(rows.map { it.copy(title = s.get(it.title), description = s.get(it.description)) }, {}, {}, {})
        }) { compose.onNodeWithTag("allow_default_sms").assertIsDisplayed() }
    }

    @Test fun cantWorkYet() = each("cant_work_yet", { OnboardingCantWorkYet(onRetry = {}, onClose = {}) }) {
        compose.onNodeWithTag("declined_retry").assertIsDisplayed()
    }

    @Test fun messagesWithNavigation() {
        val items = (1L..6L).map { i ->
            MessageSummary(MessageId(MessageKind.SMS, i), i, if (i % 2 == 0L) "VM-HDFCBK" else "+919800000000", Category.TRANSACTIONS, false, 1, false, false, false, i,
                "Rs.1,250.00 debited from A/c XX1234 on 19-12-26 to VPA shop@okaxis. Not you? Call 1800 000 0000", unread = i < 3)
        }
        each("messages", {
            val s = LocalStrings.current
            AdaptiveScaffold(
                listOf(NavDestination("messages", s.get("nav_messages"), Icons.Filled.Sms), NavDestination("reminders", s.get("nav_reminders"), Icons.Filled.Alarm),
                    NavDestination("finance", s.get("nav_finance"), Icons.Filled.AccountBalanceWallet)),
                selected = "messages", onSelect = {},
            ) { MessagesScreen(MessagesUiState(items = items, unread = MessageFilter.unreadCounts(items), isDefaultSmsApp = false), {}, {}, {}, {}) }
        }) {
            val expected = when (WindowLayout.forWidthDp(c.w).navigation) { NavigationKind.BOTTOM_BAR -> "nav_bottom"; NavigationKind.RAIL -> "nav_rail"; NavigationKind.DRAWER -> "nav_drawer" }
            compose.onNodeWithTag(expected).assertExists()
            compose.onNodeWithTag("search").assertIsDisplayed()
            compose.onNodeWithTag("overflow").assertIsDisplayed()
            compose.onNodeWithTag("banner_make_default").assertIsDisplayed()
        }
    }

    @Test fun settings() = each("settings", { SettingsScreen(AppSettings(), isXiaomiFamily = true, onChange = {}, onOpen = {}) }) {
        compose.onNodeWithTag("settings_theme").assertIsDisplayed()
    }

    @Test fun helpAndSupport() = each("help", { HelpAndSupportScreen(versionName = "2026.12.19", onContactSupport = {}, onSendFeedback = {}, copyrightYear = 2026, logo = { MecresLogo(Modifier.width(140.dp)) }) }) {
        compose.onNodeWithTag("contact_support").assertIsDisplayed()
        compose.onNodeWithTag("send_feedback").assertIsDisplayed()
    }
}
