package com.mecres.smsorganizer

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.Column
import android.widget.Toast
import com.mecres.core.telemetry.FeedbackSurvey
import com.mecres.core.telemetry.PiiScrubber
import com.mecres.core.ui.FeedbackScreen
import com.mecres.core.ui.HelpAndSupportScreen
import com.mecres.core.ui.Mood
import com.mecres.core.ui.SupportEmail
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.mecres.core.designsystem.MecresTheme
import com.mecres.core.ui.AdaptiveScaffold
import com.mecres.core.ui.LocalStrings
import com.mecres.core.ui.NavDestination
import com.mecres.core.ui.str
import com.mecres.smsorganizer.messages.MessagesScreen
import com.mecres.smsorganizer.messages.MessagesUiState
import com.mecres.smsorganizer.onboarding.AndroidPermissionChecker
import com.mecres.smsorganizer.onboarding.ConfirmStore
import com.mecres.smsorganizer.onboarding.DeviceInfo
import com.mecres.smsorganizer.onboarding.OnboardingCantWorkYet
import com.mecres.smsorganizer.onboarding.OnboardingPermissions
import com.mecres.smsorganizer.onboarding.OnboardingViewModel
import com.mecres.smsorganizer.onboarding.OnboardingWelcome
import com.mecres.smsorganizer.onboarding.SystemIntents
import com.mecres.smsorganizer.onboarding.SystemRequest
import com.mecres.smsorganizer.telephony.DefaultSmsRole
import dagger.hilt.android.AndroidEntryPoint

/** Where the app is in the first-run flow. Saved, so rotation or process death keeps the step. */
enum class Stage { WELCOME, PERMISSIONS, CANT_WORK_YET, MAIN }

/** Remembers that onboarding finished, and the "Yes, it's on" answers for rows Android cannot read. */
/** Placeholder until the real Mecres support mailbox exists. */
private const val SUPPORT_ADDRESS = "support@mecres.invalid"

class OnboardingPrefs(context: Context) : ConfirmStore {
    private val p = context.applicationContext.getSharedPreferences("onboarding", Context.MODE_PRIVATE)
    var done: Boolean
        get() = p.getBoolean("done", false)
        set(v) { p.edit().putBoolean("done", v).apply() }
    override fun isConfirmed(id: String) = p.getBoolean("confirmed_$id", false)
    override fun confirm(id: String) { p.edit().putBoolean("confirmed_$id", true).apply() }
}

/**
 * First run: Welcome, Permissions (Needed / Optional), "can't work yet" when the SMS role is declined; then the
 * three tabs (Messages default, Reminders, Finance) on an adaptive scaffold. AppCompatActivity so
 * AppCompatDelegate.setApplicationLocales() works on every API level.
 * TODO(M2-M13): EU/UK consent card, first scan, thread, compose, Reminders and Finance screens, data wiring.
 */
@AndroidEntryPoint
class MainActivity : AppCompatActivity() {
    private val prefs by lazy { OnboardingPrefs(this) }

    private val onboarding: OnboardingViewModel by viewModels {
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                OnboardingViewModel(AndroidPermissionChecker(applicationContext), DeviceInfo(Build.MANUFACTURER, Build.BRAND, Build.VERSION.SDK_INT), prefs) as T
        }
    }

    /** Set from composition so the role result can move the flow; read only on the main thread. */
    private var onRoleResult: (Boolean) -> Unit = {}

    private val roleLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        onboarding.onResume()
        onRoleResult(DefaultSmsRole.isHeld(this))
    }
    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { onboarding.onResume() }

    override fun onResume() {
        super.onResume()
        onboarding.onResume() // rows done in system settings turn Done on return
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val strings = ResourceStrings(this)
        setContent {
            CompositionLocalProvider(LocalStrings provides strings) {
                MecresTheme {
                    Surface(color = MaterialTheme.colorScheme.background) {
                        var stage by rememberSaveable { mutableStateOf(if (prefs.done) Stage.MAIN else Stage.WELCOME) }
                        SideEffect { onRoleResult = { held -> if (!held && stage == Stage.PERMISSIONS) stage = Stage.CANT_WORK_YET } }
                        when (stage) {
                            Stage.WELCOME -> Insets { OnboardingWelcome(onGetStarted = { stage = Stage.PERMISSIONS }, onLanguage = ::openLanguageSettings, onPrivacyPolicy = {}, logo = { MecresBrandMark() }) }
                            Stage.PERMISSIONS -> Insets {
                                OnboardingPermissions(onboarding, onRequest = { r -> if (!handle(r)) stage = Stage.CANT_WORK_YET }, onFinish = { prefs.done = true; stage = Stage.MAIN })
                            }
                            Stage.CANT_WORK_YET -> Insets { OnboardingCantWorkYet(onRetry = { stage = Stage.PERMISSIONS; handle(SystemRequest.SmsRole) }, onClose = ::finish) }
                            Stage.MAIN -> Main()
                        }
                    }
                }
            }
        }
    }

    @androidx.compose.runtime.Composable
    private fun Insets(content: @androidx.compose.runtime.Composable () -> Unit) {
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) { content() }
    }

    @androidx.compose.runtime.Composable
    private fun Main() {
        var screen by rememberSaveable { mutableStateOf("main") }
        var sending by rememberSaveable { mutableStateOf(false) }
        if (screen != "main") {
            Insets {
                Column {
                    TextButton(onClick = { screen = if (screen == "feedback") "help" else "main" }) { Text(str("common_back")) }
                    if (screen == "help") {
                        HelpAndSupportScreen(
                            versionName = BuildConfig.VERSION_NAME,
                            onContactSupport = ::contactSupport,
                            onSendFeedback = { screen = "feedback" },
                            logo = { MecresLogo(Modifier.width(140.dp)) },
                        )
                    } else {
                        FeedbackScreen(sending = sending, onSend = { mood, text ->
                            sending = true
                            sendFeedback(mood, text) { ok ->
                                sending = false
                                Toast.makeText(this@MainActivity, if (ok) "Thanks for your feedback" else "Couldn't send it. Check your internet connection and try again.", Toast.LENGTH_LONG).show()
                                if (ok) screen = "help"
                            }
                        })
                    }
                }
            }
            return
        }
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
                "messages" -> MessagesScreen(
                    MessagesUiState(isDefaultSmsApp = DefaultSmsRole.isHeld(this@MainActivity)),
                    onFilter = {}, onSearch = {}, onMenu = { screen = "help" }, onOpen = {},
                    onMakeDefault = { handle(SystemRequest.SmsRole) },
                )
                else -> Unit
            }
        }
    }

    /** Contact support: an email with the app, version, Android version and phone model, nothing else. */
    private fun contactSupport() {
        val body = SupportEmail.body("Mecres SMS Organizer", BuildConfig.VERSION_NAME, Build.VERSION.RELEASE, Build.MODEL)
        val i = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$SUPPORT_ADDRESS"))
            .putExtra(Intent.EXTRA_SUBJECT, "Mecres SMS Organizer").putExtra(Intent.EXTRA_TEXT, body)
        runCatching { startActivity(i) }
    }

    /** Feedback goes to PostHog only: the text is scrubbed first, then posted off the main thread. */
    private fun sendFeedback(mood: Int, text: String, done: (Boolean) -> Unit) {
        val clean = PiiScrubber.scrub(text.trim()).take(2000)
        val bodies = FeedbackSurvey.bodies(Mood.answer(mood), clean, BuildConfig.VERSION_NAME, "fb-" + java.util.UUID.randomUUID())
        kotlin.concurrent.thread {
            val ok = bodies.isNotEmpty() && bodies.map { FeedbackSurvey.post(it) }.all { it }
            runOnUiThread { done(ok) }
        }
    }

    /**
     * Opens what a permission row asks for. Returns false only when the SMS role cannot be requested at all
     * (no telephony, or the role is not available), so the flow can explain why the app can't work.
     */
    private fun handle(r: SystemRequest): Boolean {
        SystemIntents.runtimePermission(r)?.let { p ->
            if (r == SystemRequest.Notifications && Build.VERSION.SDK_INT < 33) onboarding.onResume() else permissionLauncher.launch(p)
            return true
        }
        val intent = SystemIntents.forRequest(this, r) ?: return r != SystemRequest.SmsRole
        return try {
            if (r == SystemRequest.SmsRole) roleLauncher.launch(intent) else startActivity(intent)
            true
        } catch (e: ActivityNotFoundException) {
            // A phone maker removed the screen: fall back to App info, which every phone has.
            runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }
            r != SystemRequest.SmsRole
        }
    }

    /** Android 13+ has a per-app language screen. Older phones: TODO(M2) in-app picker (AppCompatDelegate). */
    private fun openLanguageSettings() {
        if (Build.VERSION.SDK_INT >= 33) {
            runCatching { startActivity(Intent(Settings.ACTION_APP_LOCALE_SETTINGS, Uri.parse("package:$packageName"))) }
        }
    }
}
