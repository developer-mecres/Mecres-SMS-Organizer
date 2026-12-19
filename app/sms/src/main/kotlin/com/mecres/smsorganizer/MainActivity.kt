package com.mecres.smsorganizer

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Sms
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.mecres.core.designsystem.MecresTheme
import com.mecres.core.ui.AdaptiveScaffold
import com.mecres.core.ui.LocalStrings
import com.mecres.core.ui.NavDestination
import com.mecres.core.ui.str
import com.mecres.smsorganizer.messages.MessagesScreen
import com.mecres.smsorganizer.messages.MessagesUiState
import dagger.hilt.android.AndroidEntryPoint

/**
 * Three bottom tabs (Messages default, Reminders, Finance) on an adaptive scaffold. AppCompatActivity so
 * AppCompatDelegate.setApplicationLocales() works on every API level.
 * TODO(M2-M13): wire ViewModels, onboarding gate, thread, compose, Reminders and Finance screens.
 */
@AndroidEntryPoint
class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val strings = ResourceStrings(this)
        setContent {
            CompositionLocalProvider(LocalStrings provides strings) {
                MecresTheme {
                    var tab by rememberSaveable { mutableStateOf("messages") }
                    AdaptiveScaffold(
                        destinations = listOf(
                            NavDestination("messages", str("nav_messages"), Icons.Filled.Sms),
                            NavDestination("reminders", str("nav_reminders"), Icons.Filled.Alarm),
                            NavDestination("finance", str("nav_finance"), Icons.Filled.AccountBalanceWallet),
                        ),
                        selected = tab,
                        onSelect = { tab = it },
                    ) { _ ->
                        when (tab) {
                            "messages" -> MessagesScreen(MessagesUiState(), onFilter = {}, onSearch = {}, onMenu = {}, onOpen = {})
                            else -> Unit
                        }
                    }
                }
            }
        }
    }
}
