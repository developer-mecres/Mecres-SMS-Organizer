package com.mecres.smsorganizer

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mecres.core.ui.str

@Composable
private fun isDarkBackground() = MaterialTheme.colorScheme.background.luminance() < 0.5f

/**
 * The Mecres logo (symbol + MECRES wordmark), from branding/signature-rings/svg: the dark version
 * on a dark background and the light version otherwise, so the wordmark always reads.
 */
@Composable
fun MecresLogo(modifier: Modifier = Modifier) {
    Image(
        painterResource(if (isDarkBackground()) R.drawable.ic_mecres_logo_dark else R.drawable.ic_mecres_logo_light),
        null, modifier.aspectRatio(187.67f / 72f),
    )
}

/**
 * Top of the stacked product lockup (branding/README.md): the large Mecres symbol, then MECRES in
 * spaced capitals in the app's own font. The product name follows it, larger, as the screen's title.
 */
@Composable
fun MecresBrandMark(modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Image(
            painterResource(if (isDarkBackground()) R.drawable.ic_mecres_symbol_dark else R.drawable.ic_mecres_symbol_light),
            null, Modifier.size(112.dp),
        )
        Text(
            str("brand_company"),
            style = MaterialTheme.typography.titleSmall.copy(letterSpacing = 4.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
