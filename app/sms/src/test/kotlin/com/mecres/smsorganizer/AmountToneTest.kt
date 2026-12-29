package com.mecres.smsorganizer

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import com.mecres.core.common.Money
import com.mecres.core.designsystem.MecresColors
import com.mecres.core.designsystem.MecresTheme
import com.mecres.core.ui.LocalStrings
import com.mecres.smsorganizer.finance.Account
import com.mecres.smsorganizer.finance.AccountType
import com.mecres.smsorganizer.finance.Direction
import com.mecres.smsorganizer.finance.FinanceOverview
import com.mecres.smsorganizer.finance.RangeKind
import com.mecres.smsorganizer.finance.Txn
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode

/**
 * Credit in green, debit in red, with the + / − sign kept for colour-blind users and screen readers, and a small grey
 * note that amounts come from texts (Arif, 29 Dec 2026; REQUESTS.md A-01 to A-06).
 */
class AmountColourContrastTest {
    private fun contrast(a: Color, b: Color): Double {
        val (hi, lo) = listOf(a.luminance() + 0.05, b.luminance() + 0.05).sortedDescending()
        return hi.toDouble() / lo
    }

    /** WCAG AA for normal text (4.5:1) on every background a transaction row or total sits on, light and dark. */
    @Test fun greenAndRedAreReadableInBothThemes() {
        for ((name, c) in listOf("dark" to MecresColors.Dark, "light" to MecresColors.Light)) {
            for (credit in listOf(true, false)) {
                val tone = amountColor(c, credit)
                for ((bg, color) in listOf("surface" to c.surface, "rowAlt" to c.rowAlt, "surface2" to c.surface2, "background" to c.background)) {
                    assertWithMessage("$name ${if (credit) "credit" else "debit"} on $bg").that(contrast(tone, color)).isAtLeast(4.5)
                }
            }
        }
    }

    @Test fun creditIsGreenAndDebitIsRed() {
        for (c in listOf(MecresColors.Dark, MecresColors.Light)) {
            val green = amountColor(c, credit = true)
            val red = amountColor(c, credit = false)
            assertThat(green.green).isGreaterThan(green.red)
            assertThat(red.red).isGreaterThan(red.green)
        }
    }

    /** "Subtle" still has to be readable: the note's grey passes AA too. */
    @Test fun theNoteIsGreyButReadable() {
        for (c in listOf(MecresColors.Dark, MecresColors.Light)) {
            for (bg in listOf(c.surface, c.background)) assertThat(contrast(c.ink2, bg)).isAtLeast(4.5)
        }
    }
}

@RunWith(RobolectricTestRunner::class)
class AmountToneTest {
    @get:Rule val compose = createComposeRule()
    private val strings = ResourceStrings(ApplicationProvider.getApplicationContext())
    private val now = System.currentTimeMillis()
    private val txns = listOf(
        Txn(1, 1, now, Money(10_000_00, "INR"), Direction.IN, "IB FUNDS TRANSFER"),
        Txn(2, 1, now - 60_000, Money(950_00, "INR"), Direction.OUT, "Shop"),
    )
    private val finance = FinanceState(
        FinanceOverview.compute(listOf(Account(1, "HDFC", AccountType.SAVINGS, "2083", "INR", "IN")), emptyList()), txns, mapOf(1L to "HDFC ··2083"),
    )
    private fun tone(value: String) = SemanticsMatcher.expectValue(AmountToneKey, value)

    private fun account(dark: Boolean = true) = compose.setContent {
        CompositionLocalProvider(LocalStrings provides strings) {
            MecresTheme(dark = dark) { AccountScreen(1, finance, RangeKind.ALL_TIME, {}, {}, {}, today = LocalDate.now(ZoneOffset.UTC), zone = ZoneOffset.UTC) }
        }
    }

    @Test fun moneyInIsGreenWithAPlusAndMoneyOutIsRedWithAMinus() {
        account()
        val credit = compose.onNodeWithTag("amount_1", useUnmergedTree = true).fetchSemanticsNode()
        val debit = compose.onNodeWithTag("amount_2", useUnmergedTree = true).fetchSemanticsNode()
        assertThat(credit.config[AmountToneKey]).isEqualTo("credit")
        assertThat(debit.config[AmountToneKey]).isEqualTo("debit")
        assertThat(credit.config[SemanticsProperties.Text].joinToString()).startsWith("+")
        assertThat(debit.config[SemanticsProperties.Text].joinToString()).startsWith("−")
    }

    @Test fun lightThemeToo() {
        account(dark = false)
        assertThat(compose.onNodeWithTag("amount_1", useUnmergedTree = true).fetchSemanticsNode().config[AmountToneKey]).isEqualTo("credit")
    }

    @Test fun periodTotalsAreColouredToo() {
        account()
        compose.onAllNodesWithTag("total_amount_credit_INR", useUnmergedTree = true).assertCountEquals(1)
        assertThat(compose.onNodeWithTag("total_amount_credit_INR", useUnmergedTree = true).fetchSemanticsNode().config[AmountToneKey]).isEqualTo("credit")
        assertThat(compose.onNodeWithTag("total_amount_debit_INR", useUnmergedTree = true).fetchSemanticsNode().config[AmountToneKey]).isEqualTo("debit")
    }

    @Test fun accountScreenShowsTheNote() {
        account()
        compose.onNodeWithTag("sms_disclaimer", useUnmergedTree = true).assertIsDisplayed()
        val text = compose.onNodeWithTag("sms_disclaimer", useUnmergedTree = true).fetchSemanticsNode().config[SemanticsProperties.Text].joinToString()
        assertThat(text).isEqualTo("Based on your SMS. Actual amounts may vary.")
    }

    @Test fun recentTransactionsShowTheNoteAndColours() {
        compose.setContent {
            CompositionLocalProvider(LocalStrings provides strings) { MecresTheme { FinanceScreen(OrganizerState(finance = finance), {}, {}, {}) } }
        }
        compose.onNodeWithTag("fin_txns").performClick()
        compose.onNodeWithTag("sms_disclaimer", useUnmergedTree = true).assertExists()
        assertThat(compose.onNodeWithTag("amount_2", useUnmergedTree = true).fetchSemanticsNode().config[AmountToneKey]).isEqualTo("debit")
    }

    @Test fun overviewShowsTheNote() {
        compose.setContent {
            CompositionLocalProvider(LocalStrings provides strings) { MecresTheme { FinanceScreen(OrganizerState(finance = finance), {}, {}, {}) } }
        }
        compose.onNodeWithTag("sms_disclaimer", useUnmergedTree = true).assertExists()
    }

    @Test fun budgetViewHasNoNote() {
        compose.setContent {
            CompositionLocalProvider(LocalStrings provides strings) { MecresTheme { FinanceScreen(OrganizerState(finance = finance), {}, {}, {}) } }
        }
        compose.onNodeWithTag("fin_budget").performClick()
        compose.onNodeWithTag("sms_disclaimer", useUnmergedTree = true).assertDoesNotExist()
    }
}


/** Tagging money in, or money out, as a Transfer (REQUESTS.md T-01 to T-06). */
@RunWith(RobolectricTestRunner::class)
class TransferTagTest {
    @get:Rule val compose = createComposeRule()
    private val strings = ResourceStrings(ApplicationProvider.getApplicationContext())
    private val now = System.currentTimeMillis()
    private val transfer = com.mecres.smsorganizer.finance.SpendCategory.TRANSFER

    private fun state(vararg t: Txn) = OrganizerState(
        finance = FinanceState(FinanceOverview.compute(listOf(Account(1, "HDFC", AccountType.SAVINGS, "2083", "INR", "IN")), emptyList()), t.toList(), mapOf(1L to "HDFC ··2083")),
    )

    @Test fun moneyInCanBeTaggedAsATransfer() {
        val credit = Txn(1, 1, now, Money(10_000_00, "INR"), Direction.IN, "IB FUNDS TRANSFER")
        val picked = mutableListOf<com.mecres.smsorganizer.finance.SpendCategory>()
        compose.setContent {
            CompositionLocalProvider(LocalStrings provides strings) {
                MecresTheme { FinanceScreen(state(credit), {}, {}, {}, onSetCategory = { _, c -> picked += c }) }
            }
        }
        compose.onNodeWithTag("fin_txns").performClick()
        compose.onNodeWithTag("txn_1").performClick()
        compose.onNodeWithTag("credit_choice_transfer").assertIsDisplayed().performClick()
        assertThat(picked).containsExactly(transfer)
    }

    @Test fun aTransferCanBeUndone() {
        val credit = Txn(1, 1, now, Money(10_000_00, "INR"), Direction.IN, "IB FUNDS TRANSFER", categoryId = transfer.id)
        val picked = mutableListOf<com.mecres.smsorganizer.finance.SpendCategory>()
        compose.setContent {
            CompositionLocalProvider(LocalStrings provides strings) {
                MecresTheme { FinanceScreen(state(credit), {}, {}, {}, onSetCategory = { _, c -> picked += c }) }
            }
        }
        compose.onNodeWithTag("fin_txns").performClick()
        compose.onNodeWithTag("txn_1").performClick()
        compose.onNodeWithTag("credit_choice_money_in").performClick()
        assertThat(picked).containsExactly(com.mecres.smsorganizer.finance.SpendCategory.OTHER)
    }

    @Test fun aTransferIsGreyWithItsOwnIconAndLabelNotGreenOrRed() {
        val t = Txn(1, 1, now, Money(10_000_00, "INR"), Direction.IN, "IB FUNDS TRANSFER", categoryId = transfer.id)
        compose.setContent {
            CompositionLocalProvider(LocalStrings provides strings) {
                MecresTheme { AccountScreen(1, state(t).finance, RangeKind.ALL_TIME, {}, {}, {}, today = LocalDate.now(ZoneOffset.UTC), zone = ZoneOffset.UTC) }
            }
        }
        val amount = compose.onNodeWithTag("amount_1", useUnmergedTree = true).fetchSemanticsNode()
        assertThat(amount.config[AmountToneKey]).isEqualTo("transfer")
        assertThat(amount.config[SemanticsProperties.Text].joinToString()).doesNotContain("+")
        compose.onNodeWithTag("transfer_icon_1", useUnmergedTree = true).assertExists()
        assertThat(compose.onNodeWithTag("transfer_icon_1", useUnmergedTree = true).fetchSemanticsNode().config[SemanticsProperties.ContentDescription].joinToString()).isEqualTo("Transfer")
    }

    @Test fun transfersAreLeftOutOfTheAccountTotals() {
        val txns = arrayOf(
            Txn(1, 1, now, Money(5_000, "INR"), Direction.IN, "SALARY"),
            Txn(2, 1, now, Money(10_000, "INR"), Direction.IN, "IB FUNDS TRANSFER", categoryId = transfer.id),
            Txn(3, 1, now, Money(700, "INR"), Direction.OUT, "SHOP"),
        )
        compose.setContent {
            CompositionLocalProvider(LocalStrings provides strings) {
                MecresTheme { AccountScreen(1, state(*txns).finance, RangeKind.ALL_TIME, {}, {}, {}, today = LocalDate.now(ZoneOffset.UTC), zone = ZoneOffset.UTC) }
            }
        }
        val credit = compose.onNodeWithTag("total_amount_credit_INR", useUnmergedTree = true).fetchSemanticsNode().config[SemanticsProperties.Text].joinToString()
        assertThat(credit).isEqualTo(moneyText(5_000, "INR"))
    }

    @Test fun onlyMoneyOutIsEverSharedWithTheCommunity() {
        val credit = Txn(1, 1, now, Money(1, "INR"), Direction.IN, "X")
        val debit = credit.copy(direction = Direction.OUT)
        assertThat(shareableChoice(credit, com.mecres.smsorganizer.finance.SpendCategory.OTHER)).isFalse()
        assertThat(shareableChoice(credit, transfer)).isFalse()
        assertThat(shareableChoice(debit, transfer)).isFalse()
        assertThat(shareableChoice(debit, com.mecres.smsorganizer.finance.SpendCategory.FOOD)).isTrue()
    }
}

private fun androidx.compose.ui.test.SemanticsNodeInteractionCollection.assertCountEquals(n: Int) =
    assertThat(fetchSemanticsNodes().size).isEqualTo(n)

/**
 * The account screen with coloured amounts and the note, on popular sizes, normal and largest font, English and Arabic,
 * light and dark: the note is on screen and fits the width. With -Proborazzi.test.record=true the run writes pictures.
 */
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RunWith(RobolectricTestRunner::class)
class AmountToneRenderingTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val now = System.currentTimeMillis()
    private val finance = FinanceState(
        FinanceOverview.compute(listOf(Account(1, "HDFC", AccountType.SAVINGS, "2083", "INR", "IN")), emptyList()),
        (1L..8L).map { Txn(it, 1, now - it * 3_600_000L, Money(it * 125_000, "INR"), if (it % 4 == 0L) Direction.IN else Direction.OUT, "Shop number $it") },
        mapOf(1L to "HDFC ··2083"),
    )

    @Test fun noteAndColoursFitEverywhere() {
        val problems = mutableListOf<String>()
        for ((n, w, h) in listOf(Triple("small phone", 360, 640), Triple("Pixel 8/9", 412, 915), Triple("phone landscape", 780, 360), Triple("tablet landscape", 1280, 800))) {
            for (font in listOf(1.0f, 2.0f)) for (lang in listOf("en", "ar")) for (dark in listOf(false, true)) {
                val c = "$n ${w}x$h font$font $lang ${if (dark) "dark" else "light"}"
                RuntimeEnvironment.setQualifiers("$lang-${if (lang == "ar") "ldrtl" else "ldltr"}-w${w}dp-h${h}dp-${if (dark) "night" else "notnight"}")
                RuntimeEnvironment.setFontScale(font)
                ActivityScenario.launch(ComponentActivity::class.java).use { sc ->
                    sc.onActivity { a ->
                        val strings = ResourceStrings(a)
                        a.setContent {
                            CompositionLocalProvider(LocalStrings provides strings) {
                                MecresTheme(dark = dark) {
                                    Surface(color = MaterialTheme.colorScheme.background) {
                                        Box(Modifier.fillMaxSize()) { AccountScreen(1, finance, RangeKind.ALL_TIME, {}, {}, {}, today = LocalDate.now(ZoneOffset.UTC), zone = ZoneOffset.UTC) }
                                    }
                                }
                            }
                        }
                    }
                    compose.waitForIdle()
                    runCatching {
                        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
                        val note = compose.onNodeWithTag("sms_disclaimer", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
                        if (note.width <= 0f || note.left < root.left - 1f || note.right > root.right + 1f || note.bottom > root.bottom + 1f) problems += "$c: note off screen ($note)"
                    }.onFailure { problems += "$c: ${it.message?.lines()?.firstOrNull()}" }
                    runCatching { captureScreenRoboImage("build/outputs/roborazzi/amounts/${n.replace(' ', '_')}__font${font}__${lang}__${if (dark) "dark" else "light"}.png") }
                }
            }
        }
        assertWithMessage("rendering problems").that(problems).isEmpty()
    }
}
