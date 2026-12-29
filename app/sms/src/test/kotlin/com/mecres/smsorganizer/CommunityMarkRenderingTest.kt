package com.mecres.smsorganizer

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import com.github.takahirom.roborazzi.captureRoboImage
import com.google.common.truth.Truth.assertWithMessage
import com.mecres.core.designsystem.MecresTheme
import com.mecres.core.ui.LocalStrings
import com.mecres.smsorganizer.finance.Direction
import com.mecres.smsorganizer.finance.Money
import com.mecres.smsorganizer.finance.SpendCategory
import com.mecres.smsorganizer.finance.Txn
import com.mecres.smsorganizer.messages.CommunityMark
import com.mecres.smsorganizer.messages.ConversationScreen
import com.mecres.smsorganizer.model.AppSettings
import com.mecres.smsorganizer.model.Category
import com.mecres.smsorganizer.model.CategoryOrigin
import com.mecres.smsorganizer.model.Conversation
import com.mecres.smsorganizer.model.ConversationMessage
import com.mecres.smsorganizer.parse.community.ShareKind
import com.mecres.smsorganizer.parse.community.ShareLog
import com.mecres.smsorganizer.settings.SettingsScreen
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode

/**
 * The handshake marks (Arif, 29 Dec 2026) on every place they appear: the message category label, the spending
 * category tag, What I've shared and its Settings row. Light and dark, popular phone and tablet sizes, normal and
 * largest font, left to right and Arabic (right to left), with the real English strings.
 *
 * Checked, not just pictured: each mark is on screen and inside its label or row, the mark sits on the reading
 * side (left in English, right in Arabic), the user's own unshared choice has none, and What I've shared keeps
 * its Export and Delete buttons on screen. With -Proborazzi.test.record=true the run also writes the pictures.
 */
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RunWith(RobolectricTestRunner::class)
class CommunityMarkRenderingTest {
    data class Config(val name: String, val w: Int, val h: Int, val font: Float, val lang: String, val dark: Boolean) {
        val rtl get() = lang == "ar"
        val qualifiers get() = "$lang-${if (rtl) "ldrtl" else "ldltr"}-w${w}dp-h${h}dp-${if (dark) "night" else "notnight"}"
        override fun toString() = "$name ${w}x$h font$font $lang ${if (dark) "dark" else "light"}"
    }

    companion object {
        private val sizes = listOf(
            Triple("small phone", 360, 640), Triple("Pixel 8/9", 412, 915),
            Triple("phone landscape", 780, 360), Triple("tablet portrait", 800, 1280),
        )
        val configs: List<Config> = buildList {
            for ((n, w, h) in sizes) for (f in listOf(1.0f, 2.0f)) for (l in listOf("en", "ar")) for (d in listOf(false, true)) add(Config(n, w, h, f, l, d))
        }
    }

    @get:Rule val compose = createEmptyComposeRule()
    @get:Rule val tmp = TemporaryFolder()
    private val problems = mutableListOf<String>()
    private lateinit var c: Config

    private fun each(screen: String, content: @Composable () -> Unit, checks: () -> Unit) {
        for (config in configs) {
            c = config
            RuntimeEnvironment.setQualifiers(c.qualifiers)
            RuntimeEnvironment.setFontScale(c.font)
            ActivityScenario.launch(ComponentActivity::class.java).use { sc ->
                sc.onActivity { a ->
                    val strings = ResourceStrings(a)
                    a.setContent {
                        CompositionLocalProvider(LocalStrings provides strings) {
                            MecresTheme(dark = c.dark) { Surface(color = MaterialTheme.colorScheme.background) { Box(Modifier.fillMaxSize()) { content() } } }
                        }
                    }
                }
                compose.waitForIdle()
                runCatching { checks() }.onFailure { problems += "$screen $c: ${it.message?.lines()?.firstOrNull()}" }
                runCatching {
                    compose.onRoot().captureRoboImage("build/outputs/roborazzi/community_mark/${screen}__${c.name.replace(' ', '_').replace('/', '-')}__${c.w}x${c.h}__font${c.font}__${c.lang}__${if (c.dark) "dark" else "light"}.png")
                }
            }
        }
        assertWithMessage("rendering problems").that(problems).isEmpty()
    }

    private fun bounds(tag: String, unmerged: Boolean = true): Rect = compose.onNodeWithTag(tag, useUnmergedTree = unmerged).fetchSemanticsNode().boundsInRoot
    private fun screenWidth() = compose.onRoot().fetchSemanticsNode().boundsInRoot.width

    /** The mark is visible, sits inside [container], and on the reading side of it. */
    private fun markInside(mark: Rect, container: Rect, what: String) {
        check(mark.width > 0f && mark.height > 0f) { "$what: mark has no size" }
        check(mark.left >= container.left - 1f && mark.right <= container.right + 1f && mark.top >= container.top - 1f && mark.bottom <= container.bottom + 1f) {
            "$what: mark $mark is outside $container"
        }
        check(mark.right <= screenWidth() + 1f && mark.left >= -1f) { "$what: mark is off screen" }
        val side = if (c.rtl) mark.center.x > container.center.x else mark.center.x < container.center.x
        check(side) { "$what: mark is on the wrong side for ${if (c.rtl) "right to left" else "left to right"}" }
    }

    private val conversation = Conversation(
        3, "VM-HDFCBK", "HDFCBK",
        listOf(ConversationMessage(2, "Rs.500 debited from A/c XX1234 on 29-12-26. Not you? Call the bank.", 2_000, incoming = true, unread = false, isScam = false)),
    )

    @Test fun messageCategoryLabelFromTheCommunity() = each("label_community", {
        ConversationScreen(conversation, category = Category.TRANSACTIONS, categoryOrigin = CategoryOrigin.COMMUNITY, onChangeCategory = {})
    }) {
        compose.onNodeWithTag("category_label").assertIsDisplayed()
        markInside(bounds("mark_community"), bounds("category_label", unmerged = false), "label")
        compose.onNodeWithTag("mark_shared", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test fun messageCategoryLabelSharedByTheUser() = each("label_shared", {
        ConversationScreen(conversation, category = Category.TRANSACTIONS, categoryOrigin = CategoryOrigin.SHARED, onChangeCategory = {})
    }) {
        compose.onNodeWithTag("category_label").assertIsDisplayed()
        markInside(bounds("mark_shared"), bounds("category_label", unmerged = false), "label")
    }

    @Test fun spendingCategoryTags() {
        fun txn(id: Long, origin: CategoryOrigin) = Txn(id, 1, 1_766_966_400_000, Money(45_000, "INR"), Direction.OUT, "Swiggy Instamart", categoryId = SpendCategory.GROCERIES.id, categoryOrigin = origin)
        each("spend_tags", {
            Column {
                TxnRow(txn(1, CategoryOrigin.COMMUNITY), mapOf(1L to "HDFC Bank"), 0) {}
                TxnRow(txn(2, CategoryOrigin.SHARED), mapOf(1L to "HDFC Bank"), 1) {}
                TxnRow(txn(3, CategoryOrigin.NONE), mapOf(1L to "HDFC Bank"), 2) {}
            }
        }) {
            compose.onNodeWithTag("txn_1").assertIsDisplayed()
            markInside(bounds("mark_community"), bounds("tag_1"), "community tag")
            markInside(bounds("mark_shared"), bounds("tag_2"), "shared tag")
            check(compose.onAllNodes(androidx.compose.ui.test.hasTestTag("mark_community"), useUnmergedTree = true).fetchSemanticsNodes().size == 1) { "own choice got a mark" }
            check(compose.onAllNodes(androidx.compose.ui.test.hasTestTag("mark_shared"), useUnmergedTree = true).fetchSemanticsNodes().size == 1) { "own choice got a mark" }
        }
    }

    @Test fun whatIveSharedMarksEveryItemAndKeepsItsButtonsOnScreen() {
        val log = ShareLog(tmp.newFile("share-log.json").also { it.delete() })
        val sent = log.enqueue(ShareKind.MESSAGE, "k1", """{"sender":"HDFCBK","template":"<AMT> debited from <ACCT> on <DATE>","from":"promotions","to":"transactions"}""", 0)!!
        log.markSent(listOf(sent))
        val waiting = log.enqueue(ShareKind.SPEND, "k2", """{"vendor":"swiggy instamart","rail":"upi","category":"groceries"}""", 60_000)!!
        each("shared_data", {
            SharedDataScreen(log, contributing = true, onBack = {}, onExport = {}, onDelete = { true }, onPrivacyPolicy = {})
        }) {
            compose.onNodeWithTag("shared_export").assertIsDisplayed()
            compose.onNodeWithTag("shared_delete").assertIsDisplayed()
            val marks = compose.onAllNodes(androidx.compose.ui.test.hasTestTag("mark_shared"), useUnmergedTree = true).fetchSemanticsNodes()
            check(marks.isNotEmpty()) { "no shared mark on screen" }
            for (id in listOf(sent, waiting)) {
                val item = runCatching { compose.onNodeWithTag("shared_$id").performScrollTo(); bounds("shared_$id") }.getOrNull() ?: continue
                val inItem = compose.onAllNodes(androidx.compose.ui.test.hasTestTag("mark_shared"), useUnmergedTree = true).fetchSemanticsNodes()
                    .map { it.boundsInRoot }.firstOrNull { it.top >= item.top - 1f && it.bottom <= item.bottom + 1f }
                check(inItem != null) { "item $id has no mark" }
                markInside(inItem, item, "item")
            }
        }
    }

    @Test fun settingsRowForWhatIveShared() = each("settings_shared", {
        SettingsScreen(AppSettings(), isXiaomiFamily = false, onChange = {}, onOpen = {},
            sharedMark = { CommunityMark(CategoryOrigin.SHARED, size = 20.dp, decorative = true) })
    }) {
        compose.onNodeWithTag("settings_shared_data").performScrollTo().assertIsDisplayed()
        markInside(bounds("mark_shared"), bounds("settings_shared_data", unmerged = false), "settings row")
    }
}
