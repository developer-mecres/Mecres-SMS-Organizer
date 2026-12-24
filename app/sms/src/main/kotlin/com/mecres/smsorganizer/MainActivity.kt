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
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.unit.dp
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
import com.mecres.core.telemetry.SurveyProduct
import com.mecres.core.telemetry.PiiScrubber
import com.mecres.core.ui.FeedbackForm
import com.mecres.core.ui.HelpAndSupportScreen
import com.mecres.core.ui.ContactSupportForm
import com.mecres.core.ui.MyTicketsList
import com.mecres.core.ui.SupportController
import com.mecres.core.ui.TicketConversation
import androidx.activity.compose.BackHandler
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import com.mecres.smsorganizer.messages.ConversationScreen
import com.mecres.smsorganizer.messages.SimDialog
import com.mecres.smsorganizer.notifications.SmsNotifier
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import javax.inject.Inject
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

    private val support by lazy { SupportController.get(this, "sms", BuildConfig.VERSION_NAME) }

    private val inbox: InboxViewModel by viewModels()
    @Inject lateinit var notifier: SmsNotifier

    /** Set from composition so the role result can move the flow; read only on the main thread. */
    private var onRoleResult: (Boolean) -> Unit = {}

    private val roleLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        onboarding.onResume()
        onRoleResult(DefaultSmsRole.isHeld(this))
    }
    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { onboarding.onResume() }

    private val photoPicker = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { inbox.onPhoto(it) }
    private val saveFile = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { inbox.saveTo(it) }

    override fun onResume() {
        super.onResume()
        onboarding.onResume() // rows done in system settings turn Done on return
        inbox.onResume()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openThreadFrom(intent)
    }

    /** A tapped notification opens its conversation. */
    private fun openThreadFrom(intent: Intent) {
        intent.getLongExtra(SmsNotifier.EXTRA_THREAD, 0L).takeIf { it != 0L }?.let(inbox::open)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) openThreadFrom(intent)
        val strings = ResourceStrings(this)
        // New support replies: on launch and every 15 minutes while the app is on screen.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    support.refresh()
                    delay(SupportController.REFRESH_MS)
                }
            }
        }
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
        // Kept above the early returns, so the tab and scroll position survive opening another screen.
        var tab by rememberSaveable { mutableStateOf("messages") }
        val listState = rememberLazyListState()
        val openThread by inbox.openThreadId.collectAsStateWithLifecycle()
        if (openThread != null) {
            val conversation by inbox.conversation.collectAsStateWithLifecycle()
            val shown = conversation?.takeIf { it.threadId == openThread }
            LifecycleResumeEffect(openThread) {
                notifier.visibleThreadId = openThread
                onPauseOrDispose { notifier.visibleThreadId = null }
            }
            LaunchedEffect(shown) { shown?.let(inbox::onConversationShown) }
            BackHandler(onBack = inbox::close)
            val reply by inbox.reply.collectAsState(kotlinx.coroutines.Dispatchers.Main.immediate)
            val sims by inbox.sims.pending.collectAsStateWithLifecycle()
            val photo by inbox.photo.preview.collectAsStateWithLifecycle(null)
            val photoFailed by inbox.photoFailed.collectAsStateWithLifecycle()
            val tooLarge = str("mms_too_large")
            Insets {
                ConversationScreen(
                    shown, onBack = inbox::close, reply = reply, onReply = inbox::onReply,
                    canReply = shown != null && inbox.canReply(shown),
                    onSend = { shown?.let(inbox::send) }, onRetry = inbox::retry,
                    photo = photo, onRemovePhoto = inbox::removePhoto, notice = tooLarge.takeIf { photoFailed },
                    onAttach = { photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    loadImage = inbox::loadImage, onDownload = inbox::download,
                    onSave = { inbox.onSaveRequested(it); saveFile.launch(it.name) },
                )
            }
            sims?.let { list ->
                SimDialog(list.map { it.subId to "${str("set_sim_n", it.slot + 1)} · ${it.name}" }, onPick = inbox.sims::pick, onDismiss = inbox.sims::dismiss)
            }
            return
        }
        if (screen != "main") {
            val back = {
                screen = when (screen) {
                    "help" -> "main"
                    "ticket" -> "tickets"
                    else -> "help"
                }
            }
            BackHandler(onBack = back)
            Insets {
                Column {
                    TextButton(onClick = back) { Text(str("common_back")) }
                    when (screen) {
                        "help" -> {
                            LaunchedEffect(Unit) { support.refresh() }
                            HelpAndSupportScreen(
                                versionName = BuildConfig.VERSION_NAME,
                                onContactSupport = { screen = "contact" },
                                onSendFeedback = { screen = "feedback" },
                                logo = { MecresLogo(Modifier.width(140.dp)) },
                                myTickets = stringResource(R.string.support_my_tickets),
                                onMyTickets = { screen = "tickets" },
                                unread = support.data.unreadCount,
                            )
                        }
                        "contact" -> ContactSupportForm(support, supportTexts())
                        "tickets" -> MyTicketsList(support, supportTexts(), onOpen = { support.open(it); screen = "ticket" })
                        "ticket" -> TicketConversation(support, supportTexts())
                        else -> FeedbackForm(SurveyProduct.SmsOrganizer, BuildConfig.VERSION_NAME, feedbackTexts(), scrub = PiiScrubber::scrub, onResult = { ok ->
                            Toast.makeText(this@MainActivity, if (ok) "Thanks for your feedback" else "Couldn't send it. Check your internet connection and try again.", Toast.LENGTH_LONG).show()
                            if (ok) screen = "help"
                        })
                    }
                }
            }
            return
        }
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
                "messages" -> {
                    val state by inbox.messages.collectAsStateWithLifecycle()
                    MessagesScreen(
                        state, onFilter = inbox::onFilter, onSearch = {}, onMenu = { screen = "help" }, onOpen = { inbox.open(it.threadId) },
                        onMakeDefault = { handle(SystemRequest.SmsRole) }, listState = listState,
                        onNew = { startActivity(Intent(this@MainActivity, ComposeActivity::class.java)) },
                    )
                }
                else -> Unit
            }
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
