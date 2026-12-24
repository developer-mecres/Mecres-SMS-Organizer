package com.mecres.smsorganizer.messages

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import com.mecres.core.ui.str
import com.mecres.smsorganizer.scam.LinkPolicy
import com.mecres.smsorganizer.scam.TextSegment

/**
 * A message's text. Web links open in the browser; in a scam message they are plain text, and opening one takes a
 * second, warned step. Only addresses that [LinkPolicy.browserUrl] accepts are ever passed to [onOpenLink].
 */
@Composable
internal fun MessageBody(id: Long, body: String, isScam: Boolean, onOpenLink: (url: String, scam: Boolean) -> Unit) {
    val segments = remember(body, isScam) { LinkPolicy.segments(body, isScam) }
    var asking by rememberSaveable { mutableStateOf<String?>(null) }
    val style = TextLinkStyles(SpanStyle(color = MaterialTheme.colorScheme.primary, textDecoration = TextDecoration.Underline))
    val text = buildAnnotatedString {
        for (segment in segments) {
            val url = (segment as? TextSegment.Link)?.let { LinkPolicy.browserUrl(it.text) }
            if (url == null) append(segment.text)
            else withLink(LinkAnnotation.Clickable(url, style) { onOpenLink(url, false) }) { append(segment.text) }
        }
    }
    Column {
        Text(text)
        for (link in segments.filterIsInstance<TextSegment.BlockedLink>().mapNotNull { LinkPolicy.browserUrl(it.text) }.distinct()) {
            TextButton(onClick = { asking = link }, modifier = Modifier.testTag("open_anyway_$id")) { Text(str("link_open_anyway")) }
        }
    }
    asking?.let { url ->
        val host = url.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#')
        AlertDialog(
            onDismissRequest = { asking = null },
            title = { Text(str("link_blocked_title")) },
            text = { Text(str("link_blocked_body", host)) },
            // The safe choice is the main button.
            confirmButton = { TextButton(onClick = { asking = null }, modifier = Modifier.testTag("keep_safe")) { Text(str("link_keep_safe")) } },
            dismissButton = { TextButton(onClick = { asking = null; onOpenLink(url, true) }, modifier = Modifier.testTag("open_confirm")) { Text(str("link_open_anyway")) } },
        )
    }
}
