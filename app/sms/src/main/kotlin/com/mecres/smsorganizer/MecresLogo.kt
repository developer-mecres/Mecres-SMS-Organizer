package com.mecres.smsorganizer

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource

/**
 * The Mecres logo (symbol + MECRES wordmark), from branding/signature-rings/svg: the dark version
 * on a dark background and the light version otherwise, so the wordmark always reads.
 */
@Composable
fun MecresLogo(modifier: Modifier = Modifier) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    Image(
        painterResource(if (dark) R.drawable.ic_mecres_logo_dark else R.drawable.ic_mecres_logo_light),
        null, modifier.aspectRatio(187.67f / 72f),
    )
}
