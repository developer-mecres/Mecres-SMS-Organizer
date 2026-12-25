package com.mecres.smsorganizer

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mecres.core.ui.str
import com.mecres.smsorganizer.messages.MessagesUiState

/** The splash screen gives way to the normal screen after this long, whatever the loading does. */
internal const val SPLASH_MAX_MS = 10_000L

/** Only while there is nothing at all to show yet. Without the SMS role the list says so instead. */
internal fun showSplash(state: MessagesUiState): Boolean = state.isDefaultSmsApp && state.loading && state.items.isEmpty()

/** Large logo and app name, shown while the first conversations are read. */
@Composable
internal fun SplashScreen(modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(modifier.fillMaxSize().background(colors.background).testTag("splash"), contentAlignment = Alignment.Center) {
        // Large, and still leaves room for the name on a short or sideways screen.
        val logo = (minOf(maxWidth, maxHeight) * 0.45f).coerceIn(96.dp, 240.dp)
        Column(Modifier.padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Image(
                painterResource(if (colors.background.luminance() < 0.5f) R.drawable.ic_mecres_symbol_dark else R.drawable.ic_mecres_symbol_light),
                null, Modifier.size(logo).testTag("splash_logo"),
            )
            Text(str("brand_company"), style = MaterialTheme.typography.titleSmall.copy(letterSpacing = 4.sp), color = colors.onSurfaceVariant)
            Text(str("product_name"), style = MaterialTheme.typography.headlineLarge, color = colors.onBackground, textAlign = TextAlign.Center, modifier = Modifier.testTag("splash_name"))
            CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
        }
    }
}
