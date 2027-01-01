package com.mecres.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Language
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.mecres.core.designsystem.LocalMecresColors
import kotlinx.coroutines.launch

/** One benefit: an icon in a circle, a title and one line. */
data class WelcomeCard(val icon: ImageVector, val title: String, val body: String)

/** One slide of the welcome screen. The first slide shows the brand above its cards, so its [title] is null. */
data class WelcomeSlide(val title: String?, val cards: List<WelcomeCard>)

/**
 * Welcome in the Mecres style (Battery Doctor): logo (with the company name), product name and icon cards, as slides to swipe or
 * step through. The dots and the button stay pinned under the scrolling slide; the last slide has the privacy link and
 * Get started.
 */
@Composable
fun WelcomeScreen(
    appName: String,
    tagline: String,
    slides: List<WelcomeSlide>,
    nextLabel: String,
    onLanguage: () -> Unit,
    onPrivacyPolicy: () -> Unit,
    onGetStarted: () -> Unit,
    modifier: Modifier = Modifier,
    logo: @Composable () -> Unit = {},
) {
    val pager = rememberPagerState { slides.size }
    val scope = rememberCoroutineScope()
    val last = pager.currentPage == slides.lastIndex
    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.End) {
            AssistChip(onClick = onLanguage, label = { Text(str("common_change_language")) },
                leadingIcon = { Icon(Icons.Filled.Language, contentDescription = null) }, modifier = Modifier.testTag("language_pill"))
        }
        HorizontalPager(pager, Modifier.weight(1f)) { page ->
            val slide = slides[page]
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp, 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (slide.title == null) {
                    logo()
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(appName, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
                    }
                    Text(tagline, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
                } else {
                    Text(slide.title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 24.dp).semantics { heading() })
                }
                slide.cards.forEachIndexed { i, c -> BenefitCard(c, Modifier.testTag("welcome_card_${page}_$i")) }
            }
        }
        Column(Modifier.fillMaxWidth().padding(20.dp, 8.dp, 20.dp, 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            PageDots(pager.currentPage, slides.size)
            if (last) {
                TextButton(onClick = onPrivacyPolicy, modifier = Modifier.testTag("privacy_link")) { Text(str("common_privacy_policy")) }
                Button(onClick = onGetStarted, modifier = Modifier.fillMaxWidth().testTag("get_started")) { Text(str("common_get_started")) }
            } else {
                Button(onClick = { scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp).testTag("welcome_next")) { Text(nextLabel) }
            }
        }
    }
}

@Composable
private fun BenefitCard(card: WelcomeCard, modifier: Modifier) {
    Row(
        modifier.fillMaxWidth().background(LocalMecresColors.current.rowAlt, RoundedCornerShape(16.dp)).padding(16.dp)
            .semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(44.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape), contentAlignment = Alignment.Center) {
            Icon(card.icon, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
        }
        Column(Modifier.weight(1f)) {
            Text(card.title, style = MaterialTheme.typography.titleSmall)
            Text(card.body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Where the reader is among [count] slides. Decorative: TalkBack reads the slide itself. */
@Composable
fun PageDots(page: Int, count: Int) {
    Row(Modifier.clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(count) { i ->
            Box(Modifier.size(8.dp).background(if (i == page) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, CircleShape))
        }
    }
}
