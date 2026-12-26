package com.mecres.smsorganizer

import androidx.compose.material3.ListItemDefaults
import androidx.compose.runtime.Composable
import com.mecres.core.designsystem.LocalMecresColors

/** List row colors with the same soft tint on every second row as the message list. [index] counts from 0. */
@Composable
internal fun rowColors(index: Int) =
    ListItemDefaults.colors(containerColor = if (index % 2 == 1) LocalMecresColors.current.rowAlt else ListItemDefaults.containerColor)
