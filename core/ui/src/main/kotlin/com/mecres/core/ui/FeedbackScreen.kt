package com.mecres.core.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import com.mecres.core.telemetry.FeedbackSurvey
import com.mecres.core.telemetry.SurveyProduct
import java.util.UUID
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The mood of the two smileys, the same in every Mecres app. Index 0 is happy, 1 is angry. */
object Mood {
    /** Colour emoji, so they stay coloured whatever the theme. */
    val faces = listOf("\uD83D\uDE0A", "\uD83D\uDE20")

    fun answer(mood: Int): String? = FeedbackSurvey.mood(mood)

    /** Submit needs a message; a face alone is sent when the form is closed. */
    fun canSend(text: String) = text.isNotBlank()
}

/** OS name and version, for feedback and support requests. */
fun androidOs(): String = "Android ${Build.VERSION.RELEASE.orEmpty()}".trim()

/** Every word on the feedback form, so each app uses its own string resources. */
class FeedbackTexts(
    val productName: String,
    val howLike: String,
    val categoryLabel: String,
    /** Shown names of [FeedbackSurvey.CATEGORIES], in the same order. */
    val categories: List<String>,
    val messageLabel: String,
    val messageHint: String,
    val note: String?,
    val send: String,
    /** What each of [categories] is sent as, in the same order; the shared six unless an app adds its own. */
    val sentCategories: List<String> = FeedbackSurvey.CATEGORIES,
)

/** Small chips whose selected state is the theme's primary colour. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PrimaryChips(options: List<String>, selected: Int, onSelect: (Int) -> Unit, tag: String, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEachIndexed { i, label ->
            FilterChip(
                selected = i == selected, onClick = { onSelect(i) }, label = { Text(label) },
                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = c.primary, selectedLabelColor = c.onPrimary),
                modifier = Modifier.testTag("${tag}_$i"),
            )
        }
    }
}

/** The product's launcher icon and name. */
@Composable
private fun ProductHeader(name: String) {
    val context = LocalContext.current
    val icon = remember {
        val size = (48 * context.resources.displayMetrics.density).toInt()
        val drawable = context.packageManager.getApplicationIcon(context.applicationInfo)
        Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also {
            drawable.setBounds(0, 0, size, size)
            drawable.draw(Canvas(it))
        }.asImageBitmap()
    }
    Row(Modifier.testTag("feedback_header"), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Image(icon, null, Modifier.size(40.dp))
        Text(name, style = MaterialTheme.typography.titleMedium)
    }
}

private tailrec fun Context.activity(): Activity? = this as? Activity ?: (this as? ContextWrapper)?.baseContext?.activity()

/** Still on screen (or being closed for good), and not merely rotating or being reclaimed by Android. */
private fun closedByUser(activity: Activity?): Boolean {
    if (activity == null || activity.isChangingConfigurations) return false
    return activity.isFinishing || (activity as? LifecycleOwner)?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.STARTED) == true
}

/**
 * Send feedback: happy or angry, a category and a message. Submit sends the feedback response and,
 * with a face, the rating response. Leaving with a face tapped but not submitted sends the rating alone.
 */
@Composable
fun FeedbackForm(
    product: SurveyProduct,
    version: String,
    texts: FeedbackTexts,
    onResult: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    button: SupportButton = DefaultSupportButton,
    scrub: (String) -> String = { it },
    os: String = androidOs(),
    post: (String) -> Boolean = FeedbackSurvey::post,
    io: CoroutineDispatcher = Dispatchers.IO,
    background: (() -> Unit) -> Unit = { thread(block = it) },
    /** A topic chosen before the form opens (index into [FeedbackTexts.categories]), or -1 for none. */
    initialCategory: Int = -1,
) {
    var mood by rememberSaveable { mutableIntStateOf(-1) }
    var category by rememberSaveable { mutableIntStateOf(initialCategory.takeIf { it in texts.categories.indices } ?: -1) }
    var text by rememberSaveable { mutableStateOf("") }
    // One id per form, so a retry after a failed send is counted once.
    val id by rememberSaveable { mutableStateOf("fb-" + UUID.randomUUID()) }
    var rated by rememberSaveable { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val activity = LocalContext.current.activity()

    DisposableEffect(Unit) {
        onDispose {
            if (!rated && !sending && closedByUser(activity)) {
                FeedbackSurvey.ratingOnly(product, mood, version, os, id)?.let { body ->
                    mood = -1
                    background { post(body) }
                }
            }
        }
    }

    Column(
        modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ProductHeader(texts.productName)
        Text(texts.howLike, style = MaterialTheme.typography.titleSmall)
        PrimaryChips(Mood.faces, mood, { mood = if (mood == it) -1 else it }, "mood")
        Text(texts.categoryLabel, style = MaterialTheme.typography.titleSmall)
        PrimaryChips(texts.categories, category, { category = if (category == it) -1 else it }, "category")
        OutlinedTextField(
            text, { text = it.take(FeedbackSurvey.MAX_MESSAGE) }, Modifier.fillMaxWidth().heightIn(min = 120.dp).testTag("feedback_text"),
            placeholder = { Text(texts.messageHint) }, label = { Text(texts.messageLabel) },
        )
        texts.note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        button(texts.send, !sending && Mood.canSend(text), {
            val bodies = FeedbackSurvey.submitNamed(product, mood, texts.sentCategories.getOrNull(category), scrub(text.trim()), version, os, id)
            if (bodies.isNotEmpty()) {
                sending = true
                scope.launch {
                    val results = withContext(io) { bodies.map(post) }
                    val ok = results.all { it }
                    // The rating, when there is one, is the second body.
                    if (results.getOrNull(1) == true) rated = true
                    if (ok) mood = -1
                    sending = false
                    onResult(ok)
                }
            }
        }, Modifier.fillMaxWidth().testTag("feedback_send"))
    }
}
