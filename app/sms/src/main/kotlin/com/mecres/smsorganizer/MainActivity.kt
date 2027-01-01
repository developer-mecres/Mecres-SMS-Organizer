package com.mecres.smsorganizer

import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.platform.testTag
import androidx.compose.runtime.key
import com.mecres.smsorganizer.telephony.MmsHealth
import com.mecres.smsorganizer.messages.VoiceState
import com.mecres.smsorganizer.messages.VideoControls
import com.mecres.smsorganizer.messages.VoiceControls
import android.content.pm.PackageManager
import android.Manifest
import com.mecres.smsorganizer.model.VoiceSpeed
import com.mecres.smsorganizer.messages.megabytes
import com.mecres.core.common.ErrorReport
import com.mecres.core.common.reporting
import android.content.ActivityNotFoundException
import android.view.WindowManager
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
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
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Schedule
import com.mecres.core.ui.SubHeader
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
import com.mecres.smsorganizer.schedule.needsUser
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
import com.mecres.smsorganizer.messages.isCallable
import com.mecres.smsorganizer.messages.SimDialog
import com.mecres.smsorganizer.messages.SearchScreen
import com.mecres.smsorganizer.messages.BlockedScreen
import com.mecres.smsorganizer.settings.SettingsScreen
import com.mecres.smsorganizer.settings.SettingsTarget
import com.mecres.smsorganizer.model.AppSettings
import com.mecres.smsorganizer.model.DefaultSim
import com.mecres.smsorganizer.model.Density
import com.mecres.smsorganizer.model.LockScreenPreview
import com.mecres.smsorganizer.model.MessageFilter
import com.mecres.smsorganizer.model.OtpAutoDelete
import com.mecres.smsorganizer.model.ThemeMode
import com.mecres.smsorganizer.telephony.Sims
import com.mecres.core.telemetry.ConsentChoice
import com.mecres.core.telemetry.TelemetryEvent
import androidx.compose.runtime.remember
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

    @Inject lateinit var lock: LockController
    @Inject lateinit var txnSort: TxnSortStore
    private lateinit var unlocker: Unlocker

    /** Set from composition so the role result can move the flow; read only on the main thread. */
    private var onRoleResult: (Boolean) -> Unit = {}

    private val roleLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        onboarding.onResume()
        val held = DefaultSmsRole.isHeld(this)
        Analytics.track(if (held) TelemetryEvent.DEFAULT_SMS_SET else TelemetryEvent.DEFAULT_SMS_DECLINED)
        onRoleResult(held)
    }
    private val organizer: OrganizerViewModel by viewModels()
    private val backup: BackupViewModel by viewModels()
    private val createBackup = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { backup.save(it) }
    private val openBackup = registerForActivityResult(ActivityResultContracts.OpenDocument()) { backup.restore(it) }
    private val pickBackupToDelete = registerForActivityResult(ActivityResultContracts.OpenDocument()) { backup.pickToDelete(it) }
    private val requestedTab = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    /** A screen asked for by a notification (Scheduled messages). */
    private val requestedScreen = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    @Inject lateinit var scheduled: com.mecres.smsorganizer.schedule.ScheduledSends
    @Inject lateinit var contactNames: com.mecres.smsorganizer.telephony.ContactNames
    private val schedule by lazy {
        com.mecres.smsorganizer.schedule.ScheduleController(this, scheduled, contactNames, lifecycleScope) {
            com.mecres.smsorganizer.schedule.ScheduleAlarm.permissionIntent(this)?.let(::startActivity)
        }
    }
    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { onboarding.onResume() }

    private val SMS_PERMISSIONS = arrayOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS)

    /** Without the SMS role, the read permission alone still shows every message. */
    private var onReadResult: (Boolean) -> Unit = {}
    private val readSms = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        val granted = results[Manifest.permission.READ_SMS] == true
        inbox.onResume()
        onReadResult(granted)
    }

    private fun askToRead() {
        if (!DefaultSmsRole.canRead(this) || checkSelfPermission(Manifest.permission.RECEIVE_SMS) != PackageManager.PERMISSION_GRANTED) readSms.launch(SMS_PERMISSIONS)
    }

    /** Sending needs the SMS role: without it the user is asked for it, and what was typed stays. */
    private fun ifDefault(send: () -> Unit) {
        if (DefaultSmsRole.isHeld(this)) send() else handle(SystemRequest.SmsRole)
    }

    /** The banner button. Once Android stops asking, only the App info page can turn it on. */
    private fun allowReading() {
        if (shouldShowRequestPermissionRationale(Manifest.permission.READ_SMS)) askToRead()
        else {
            onReadResult = { granted ->
                onReadResult = {}
                if (!granted) reporting("MainActivity.readSettings") {
                    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
                }
            }
            askToRead()
        }
    }

    /** Asked the first time the microphone button is held; the next hold records. */
    private val microphone = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    private fun record() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) inbox.voice.start()
        else microphone.launch(Manifest.permission.RECORD_AUDIO)
    }

    /** Declaring CAMERA for video messages means the camera app may only be opened once it is granted. */
    private val cameraForPhoto = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) takePhoto() else cameraRefused()
    }

    /** Asked the first time a video message is held; the next hold records. */
    private val cameraForVideo = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        if (granted.values.any { !it }) cameraRefused()
    }

    private fun cameraRefused() = android.widget.Toast.makeText(this, R.string.video_camera_needed, android.widget.Toast.LENGTH_LONG).show()

    private fun takePhoto() {
        reporting("MainActivity.camera") { camera.launch(CameraShot.uri(this)) }
    }

    private fun photo() {
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) takePhoto()
        else cameraForPhoto.launch(Manifest.permission.CAMERA)
    }

    private fun film() {
        val missing = listOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO).filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) inbox.voice.startVideo() else cameraForVideo.launch(missing.toTypedArray())
    }

    private val camera = registerForActivityResult(ActivityResultContracts.TakePicture()) { taken -> if (taken) inbox.onPhoto(Uri.fromFile(CameraShot.file(this))) }
    private val photoPicker = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { inbox.onPhoto(it) }
    private val saveFile = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { inbox.saveTo(it) }

    /** "Export what I shared": the user picks where the JSON file goes. */
    private val exportShared = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { target ->
        if (target == null) return@registerForActivityResult
        lifecycleScope.launch {
            val ok = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                reporting("MainActivity.export") {
                    val text = Community.export(this@MainActivity)
                    contentResolver.openOutputStream(target)!!.use { it.write(text.toByteArray()) }
                }.isSuccess
            }
            Toast.makeText(this@MainActivity, ResourceStrings(this@MainActivity).get(if (ok) "shared_exported" else "shared_export_failed"), Toast.LENGTH_LONG).show()
        }
    }

    private fun openPrivacyPolicy() {
        reporting("MainActivity.privacy") { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://mecres.com/privacy-sms-organizer"))) }
    }

    /** The community question was answered: saved, recorded with time and policy version, and work started or stopped. */
    private fun chooseCommunity(share: Boolean, source: String) {
        val new = inbox.settings.settings.value.copy(shareCategories = share)
        inbox.settings.save(new)
        Community.onChoice(this, share, source)
        Community.schedule(this, new)
        if (share) lifecycleScope.launch { Community.refresh(this@MainActivity, new, force = true) }
    }

    /** The "Change category" picker and the Undo snackbar, over every screen of the app. */
    @androidx.compose.runtime.Composable
    private fun CategoryChangeUi(modifier: Modifier) {
        val target by inbox.categoryPicker.collectAsStateWithLifecycle()
        val settings by inbox.settings.settings.collectAsStateWithLifecycle()
        target?.let { t ->
            val shares = Community.isOn(this, settings) &&
                com.mecres.smsorganizer.parse.community.CommunityPayloads.communitySender(t.sender, t.isContact) != null
            key(t.correction.messageKey) {
                MessageCategoryDialog(t.title, t.current, shares, onMove = { c, all -> inbox.changeCategory(t, c, all) }, onDismiss = inbox::dismissCategoryPicker, origin = t.origin)
            }
        }
        val snackbar = remember { androidx.compose.material3.SnackbarHostState() }
        val change by inbox.lastCategoryChange.collectAsStateWithLifecycle()
        val movedTo = change?.let { str("cat_moved", str("chip_${it.to.name.lowercase()}")) }
        val undo = str("common_undo")
        LaunchedEffect(change) {
            val c = change ?: return@LaunchedEffect
            val result = snackbar.showSnackbar(movedTo!!, undo, withDismissAction = true, duration = androidx.compose.material3.SnackbarDuration.Long)
            if (result == androidx.compose.material3.SnackbarResult.ActionPerformed) inbox.undoCategoryChange(c) else inbox.categoryChangeShown(c)
        }
        // Above the reply box, the floating button and the navigation bar.
        androidx.compose.material3.SnackbarHost(snackbar, modifier.windowInsetsPadding(WindowInsets.safeDrawing).padding(bottom = 88.dp).testTag("category_snackbar"))
    }

    override fun onStart() {
        super.onStart()
        lock.onStart()
    }

    override fun onStop() {
        super.onStop()
        inbox.voice.release()
        lock.onStop(isChangingConfigurations)
    }

    override fun onResume() {
        super.onResume()
        onboarding.onResume() // rows done in system settings turn Done on return
        inbox.onResume()
        Community.schedule(this, inbox.settings.settings.value)
        lifecycleScope.launch {
            // The last verified list (offline too). New lists come only with the daily run (Arif, 29 Dec 2026).
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Community.loadFormats(this@MainActivity, inbox.settings.settings.value) }
            com.mecres.smsorganizer.telephony.MessageCategories.changed()
        }
        lifecycleScope.launch {
            inbox.awaitLoaded()
            organizer.onResume()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openThreadFrom(intent)
        intent.getStringExtra(OrganizerWork.EXTRA_TAB)?.let { requestedTab.value = it; inbox.close() }
    }

    /** A tapped notification opens its conversation. */
    private fun openThreadFrom(intent: Intent) {
        intent.getLongExtra(SmsNotifier.EXTRA_THREAD, 0L).takeIf { it != 0L }?.let(inbox::open)
        if (intent.getBooleanExtra(com.mecres.smsorganizer.schedule.ScheduleNotices.EXTRA_OPEN_SCHEDULED, false)) { inbox.close(); requestedScreen.value = "scheduled" }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        unlocker = Unlocker(this, lock)
        if (savedInstanceState == null) {
            Analytics.track(TelemetryEvent.APP_OPENED)
            openThreadFrom(intent)
            intent.getStringExtra(OrganizerWork.EXTRA_TAB)?.let { requestedTab.value = it }
        }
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
                val look by inbox.settings.settings.collectAsStateWithLifecycle()
                val dark = isDark(look.theme)
                SystemBarIcons(window, dark)
                // With a lock on, the app's screens stay out of screenshots and the recent apps list.
                SideEffect {
                    val flag = WindowManager.LayoutParams.FLAG_SECURE
                    if (look.appLock || look.financeLock) window.addFlags(flag) else window.clearFlags(flag)
                }
                val appLocked by lock.appLocked.collectAsStateWithLifecycle()
                val saved = rememberSaveableStateHolder()
                MecresTheme(dark = dark, compact = look.density == Density.COMPACT) {
                    Surface(color = MaterialTheme.colorScheme.background) {
                        var stage by rememberSaveable { mutableStateOf(startStage(prefs.done, DefaultSmsRole.canRead(this@MainActivity))) }
                        var communityNotice by rememberSaveable { mutableStateOf(prefs.done && Community.needsNotice(this@MainActivity)) }
                        // Community sharing comes after the permissions: it is the same screen as the one-time notice.
                        fun finishSetup() {
                            prefs.done = true
                            communityNotice = Community.needsNotice(this@MainActivity)
                            stage = Stage.MAIN
                        }
                        SideEffect {
                            // Declining the role still leaves reading: ask for that, and go on to the messages.
                            onRoleResult = { held ->
                                if (!held && stage == Stage.PERMISSIONS) {
                                    onReadResult = { granted ->
                                        onReadResult = {}
                                        if (granted) finishSetup() else stage = Stage.CANT_WORK_YET
                                    }
                                    if (DefaultSmsRole.canRead(this@MainActivity)) onReadResult(true) else readSms.launch(SMS_PERMISSIONS)
                                }
                            }
                        }
                        when (stage) {
                            Stage.WELCOME -> Insets { OnboardingWelcome(onGetStarted = { stage = Stage.PERMISSIONS }, onLanguage = ::openLanguageSettings, onPrivacyPolicy = ::openPrivacyPolicy, logo = { MecresBrandMark() }) }
                            Stage.PERMISSIONS -> Insets {
                                fun done() { Analytics.track(TelemetryEvent.ONBOARDING_DONE); finishSetup() }
                                OnboardingPermissions(
                                    onboarding,
                                    onRequest = { r -> if (!handle(r)) stage = Stage.CANT_WORK_YET },
                                    onFinish = { done() },
                                    // Skipping is fine once texts can be read; without that the app cannot work.
                                    onSkip = { if (DefaultSmsRole.canRead(this@MainActivity)) done() else stage = Stage.CANT_WORK_YET },
                                )
                            }
                            Stage.CANT_WORK_YET -> Insets { OnboardingCantWorkYet(onRetry = { stage = Stage.PERMISSIONS; handle(SystemRequest.SmsRole) }, onClose = ::finish) }
                            Stage.MAIN -> if (appLocked) {
                                Insets { LockScreen(str("lock_title")) { unlocker.authenticate(LockAction.OpenApp) } }
                            } else if (communityNotice) {
                                // After the first setup, and once for people who set up before community sharing changed.
                                Insets {
                                    CommunityOnboarding(
                                        askFirst = Community.jurisdiction(this@MainActivity).askFirst,
                                        onChoice = { share -> chooseCommunity(share, "notice"); communityNotice = false },
                                        onPrivacyPolicy = ::openPrivacyPolicy,
                                    )
                                }
                            } else {
                                // Keeps the open screen and scroll position while locked.
                                saved.SaveableStateProvider("main") {
                                    Box(Modifier.fillMaxSize()) {
                                        Main()
                                        CategoryChangeUi(Modifier.align(Alignment.BottomCenter))
                                    }
                                }
                            }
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
        val wanted by requestedTab.collectAsStateWithLifecycle()
        LaunchedEffect(wanted) { wanted?.let { tab = it; screen = "main"; requestedTab.value = null } }
        val wantedScreen by requestedScreen.collectAsStateWithLifecycle()
        LaunchedEffect(wantedScreen) { wantedScreen?.let { screen = it; requestedScreen.value = null } }
        val schedItems by scheduled.items.collectAsStateWithLifecycle()
        val schedPicks by com.mecres.smsorganizer.schedule.ScheduleController.picks.collectAsStateWithLifecycle()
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
            val voiceState by inbox.voice.state.collectAsStateWithLifecycle(VoiceState())
            val voice = VoiceControls(voiceState, ::record, inbox.voice::stop, { inbox.voice.clear() }, { inbox.voice.toggle(it) }, inbox.voice::cycleSpeed, VideoControls(::film, inbox.voice::preview, inbox.voice::toggle))
            val draft by inbox.photo.preview.collectAsStateWithLifecycle(null)
            val photoFailed by inbox.photoFailed.collectAsStateWithLifecycle()
            val tooLarge = str("mms_too_large")
            val mmsKey = remember(shown, draft != null, voiceState) {
                mmsNotice(
                    MmsHealth(this@MainActivity).notWorking(null), group = shown?.address?.contains(',') == true,
                    attaching = draft != null || voiceState.draft != null, conversation = shown,
                )
            }
            val mmsText = mmsKey?.let { str(it) }
            val blockable = shown?.address?.takeIf { ',' !in it && it.isNotBlank() }
            val listed by inbox.messages.collectAsStateWithLifecycle()
            val listedThread = remember(listed, openThread) { listed.items.firstOrNull { it.threadId == openThread } }
            val threadCategory = listedThread?.category?.takeIf { it != com.mecres.smsorganizer.model.Category.UNKNOWN }
            val question by inbox.communityQuestion.collectAsStateWithLifecycle()
            // Asked when the conversation opens, and again when a new message arrives in it.
            LaunchedEffect(openThread, shown?.messages?.firstOrNull()?.id) { openThread?.let(inbox::checkQuestion) }
            val schedKey = com.mecres.smsorganizer.schedule.ScheduleController.draftKey(openThread)
            val home = remember { com.mecres.smsorganizer.telephony.homeCountry(this@MainActivity) }
            val bubbles = remember(schedItems, shown?.threadId, shown?.address) {
                shown?.let { c ->
                    val people = recipientsOf(c.address).mapNotNull { com.mecres.smsorganizer.telephony.Recipients.sendable(it, home) }.toSet()
                    com.mecres.smsorganizer.schedule.ScheduleMatch.forConversation(schedItems, c.threadId, people).map { schedule.ui(it, wholeBatch = false) }
                }.orEmpty()
            }
            Insets {
                ConversationScreen(
                    shown, reply = reply, onReply = inbox::onReply,
                    canReply = shown != null && inbox.canReply(shown),
                    onSend = {
                        ifDefault {
                            shown?.let { c ->
                                if (schedPicks[schedKey] != null) schedule.schedule(schedKey, recipientsOf(c.address), reply, inbox.photo.file, c.threadId, inbox.sims) { inbox.onReply(""); inbox.removePhoto() }
                                else inbox.send(c)
                            }
                        }
                    },
                    onRetry = { id -> ifDefault { inbox.retry(id) } },
                    scheduled = bubbles, onScheduledTap = { schedule.actions = it to false },
                    schedule = schedule.controls(schedKey, schedPicks),
                    photo = draft?.image, photoSize = draft?.let { megabytes(it.bytes) }, onRemovePhoto = inbox::removePhoto,
                    voice = voice,
                    onCamera = ::photo, notice = tooLarge.takeIf { photoFailed } ?: mmsText,
                    onAttach = { photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    loadImage = inbox::loadImage, onDownload = inbox::download, onStar = inbox::toggleStar,
                    onReact = { id, emoji -> shown?.let { inbox.react(it, id, emoji) } }, reactionSends = shown?.let(inbox::reactionSends) == true,
                    onBlock = blockable?.takeIf { DefaultSmsRole.isHeld(this@MainActivity) }?.let { address -> { inbox.block(address) } },
                    onCall = shown?.address?.takeIf(::isCallable)?.let { number ->
                        // Opens the dialler with the number filled in; the user places the call.
                        { reporting("MainActivity.call") { startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null))) } }
                    },
                    onOpenLink = { url, scam ->
                        if (scam) Analytics.track(TelemetryEvent.SCAM_LINK_OPENED_ANYWAY)
                        // In a browser, never inside the app; the address was checked by LinkPolicy.
                        reporting("MainActivity.link") { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)) }
                    },
                    onSave = { inbox.onSaveRequested(it); saveFile.launch(it.name) },
                    category = threadCategory,
                    categoryOrigin = listedThread?.categoryOrigin ?: com.mecres.smsorganizer.model.CategoryOrigin.NONE,
                    onChangeCategory = { messageId -> inbox.pickCategory(openThread!!, messageId) },
                    question = question?.takeIf { it.threadId == openThread }?.ui,
                    onAnswerQuestion = inbox::answerQuestion,
                    onOtherAnswer = inbox::answerQuestionWithPicker,
                    onDismissQuestion = inbox::dismissQuestion,
                )
            }
            sims?.let { list ->
                SimDialog(list.map { it.subId to "${str("set_sim_n", it.slot + 1)} · ${it.name}" }, onPick = inbox.sims::pick, onDismiss = inbox.sims::dismiss)
            }
            com.mecres.smsorganizer.schedule.ScheduleOverlays(schedule)
            return
        }
        if (screen == "scheduled") {
            val back = { screen = "main" }
            BackHandler(onBack = back)
            val entries = remember(schedItems) { com.mecres.smsorganizer.schedule.ScheduleMatch.forList(schedItems).map { schedule.ui(it, wholeBatch = true) } }
            Insets { com.mecres.smsorganizer.messages.ScheduledMessagesScreen(entries, back) { schedule.actions = it to true } }
            com.mecres.smsorganizer.schedule.ScheduleOverlays(schedule)
            return
        }
        val settings by inbox.settings.settings.collectAsStateWithLifecycle()
        if (screen == "settings" || screen == "blocked" || screen == "search" || screen == "backup" || screen == "shared") {
            val back = { screen = if (screen == "blocked" || screen == "backup" || screen == "shared") "settings" else "main" }
            BackHandler(onBack = back)
            Insets {
                when (screen) {
                    "search" -> {
                        val query by inbox.query.collectAsState(kotlinx.coroutines.Dispatchers.Main.immediate)
                        val results by inbox.results.collectAsStateWithLifecycle()
                        SearchScreen(query, results, onQuery = inbox::onQuery, onBack = back, onOpen = { inbox.open(it.threadId) })
                    }
                    "backup" -> {
                        val status by backup.status.collectAsStateWithLifecycle()
                        var googleBackup by remember { mutableStateOf(AutoBackup.isOn(this@MainActivity)) }
                        BackupScreen(
                            status, backup.isDefault, back,
                            onBackUp = { backup.prepare(it); createBackup.launch("sms-organizer-${java.time.LocalDate.now()}.mbk") },
                            onRestore = { backup.prepare(it); openBackup.launch(arrayOf("*/*")) },
                            onDeleteFile = { pickBackupToDelete.launch(arrayOf("*/*")) },
                            googleBackupOn = googleBackup,
                            onGoogleBackup = { AutoBackup.setOn(this@MainActivity, it); googleBackup = it },
                        )
                        val picked by backup.pickedForDelete.collectAsStateWithLifecycle()
                        picked?.let { BackupDeleteDialog(it.name, onConfirm = backup::confirmDelete, onCancel = backup::cancelDelete) }
                    }
                    "shared" -> SharedDataScreen(
                        log = Community.log(this@MainActivity), contributing = Community.isOn(this@MainActivity, settings), onBack = back,
                        onExport = { exportShared.launch("mecres-sms-shared-${java.time.LocalDate.now()}.json") },
                        onDelete = { Community.deleteSharedData(this@MainActivity) },
                        onPrivacyPolicy = ::openPrivacyPolicy,
                    )
                    "blocked" -> {
                        val blocked by inbox.blocked.collectAsStateWithLifecycle()
                        LaunchedEffect(Unit) { inbox.loadBlocked() }
                        BlockedScreen(blocked, onBack = back, onUnblock = inbox::unblock)
                    }
                    else -> Column {
                        SubHeader(str("common_settings"), back)
                        SettingsPane(settings, onOpenScreen = { screen = it })
                    }
                }
            }
            return
        }
        if (screen == "new_reminder") {
            val back = { screen = "main" }
            BackHandler(onBack = back)
            Insets { NewReminderScreen(organizer.currency, back) { title, date, amount -> organizer.add(title, date, amount); back() } }
            return
        }
        if (screen != "main") {
            val back = {
                screen = when (screen) {
                    "help" -> "settings"
                    "ticket" -> "tickets"
                    // Opened from the category picker in Finance, so Back goes back there.
                    "suggest_category" -> "main"
                    else -> "help"
                }
            }
            BackHandler(onBack = back)
            Insets {
                Column {
                    SubHeader(if (screen == "help") str("common_help_support") else "", back)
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
                        else -> FeedbackForm(SurveyProduct.SmsOrganizer, BuildConfig.VERSION_NAME, feedbackTexts(), scrub = PiiScrubber::scrub,
                            initialCategory = if (screen == "suggest_category") NEW_CATEGORY_TOPIC else -1, onResult = { ok ->
                            Toast.makeText(this@MainActivity, if (ok) "Thanks for your feedback" else "Couldn't send it. Check your internet connection and try again.", Toast.LENGTH_LONG).show()
                            if (ok) screen = if (screen == "suggest_category") "main" else "help"
                        })
                    }
                }
            }
            return
        }
        // Once per opening of the app.
        var asked by rememberSaveable { mutableStateOf(false) }
        LaunchedEffect(Unit) { if (!asked) { asked = true; askToRead() } }
        // While the first conversations load. Forgotten after that, so the list never goes back to the splash screen.
        var splash by remember { mutableStateOf(true) }
        if (splash && tab == "messages") {
            val state by inbox.messages.collectAsStateWithLifecycle()
            if (showSplash(state)) {
                LaunchedEffect(Unit) { delay(SPLASH_MAX_MS); splash = false }
                Insets { SplashScreen() }
                return
            }
            SideEffect { splash = false }
        }
        LaunchedEffect(tab) {
            if (tab != "finance") lock.leftFinance()
            if (tab != "messages") organizer.onResume() // needed now, not after the messages have loaded
        }
        var askConsent by rememberSaveable { mutableStateOf(TelemetryInit.gate(this).showOptInCard) }
        if (askConsent) ConsentCard(
            onChoice = { share -> TelemetryInit.setChoice(this, if (share) ConsentChoice.ALLOWED else ConsentChoice.DENIED); askConsent = false },
            onLater = { askConsent = false },
        )
        AdaptiveScaffold(
            destinations = listOf(
                NavDestination("messages", str("nav_messages"), Icons.Outlined.ChatBubbleOutline),
                NavDestination("reminders", str("nav_reminders"), Icons.Outlined.Schedule),
                NavDestination("finance", str("nav_finance"), Icons.Outlined.AccountBalanceWallet),
            ),
            selected = tab,
            onSelect = { tab = it },
        ) { _ ->
            when (tab) {
                "messages" -> {
                    val state by inbox.messages.collectAsStateWithLifecycle()
                    MessagesScreen(
                        state, onFilter = inbox::onFilter, onSearch = { Analytics.track(TelemetryEvent.SEARCH_USED); screen = "search" }, onMenu = { screen = "settings" }, onOpen = { inbox.open(it.threadId) },
                        onMakeDefault = { handle(SystemRequest.SmsRole) }, onAllowReading = ::allowReading, listState = listState,
                        onNew = { ifDefault { startActivity(Intent(this@MainActivity, ComposeActivity::class.java)) } },
                        onLongPress = { inbox.pickCategory(it.threadId) },
                        scheduledCard = schedItems.takeIf { it.isNotEmpty() }?.let { items ->
                            {
                                val batches = com.mecres.smsorganizer.schedule.ScheduleMatch.forList(items)
                                val needs = batches.count { b -> b.any { it.needsUser } }
                                com.mecres.smsorganizer.messages.ScheduledCard(
                                    str("sched_card_title", batches.size),
                                    if (needs > 0) str("sched_card_needs") else str("sched_card_next", schedule.format.whenText(items.minOf { it.dueAt })),
                                    needsYou = needs > 0, onOpen = { screen = "scheduled" },
                                )
                            }
                        },
                    )
                }
                else -> if (tab == "finance" && settings.financeLock && !lock.financeOpen.collectAsStateWithLifecycle().value) {
                    LockScreen(str("set_fin_lock_short")) { unlocker.authenticate(LockAction.OpenFinance) }
                } else {
                    val data by organizer.state.collectAsStateWithLifecycle()
                    val makeDefault: () -> Unit = { handle(SystemRequest.SmsRole) }
                    if (tab == "reminders") {
                        RemindersScreen(data, onDone = { r, done -> organizer.setDone(r.id, r.kind, done) }, onAdd = { screen = "new_reminder" }, makeDefault, organizer::onResume, organizer::rebuild,
                            onRestoreBackup = { screen = "backup" })
                    } else {
                        FinanceScreen(data, makeDefault, organizer::onResume, organizer::rebuild, organizer.currency, organizer::setLimit, organizer::setCategory, onMenu = { screen = "settings" },
                            showBalance = settings.showBalance, onShowBalance = { inbox.settings.save(settings.copy(showBalance = it)) },
                            shares = Community.isOn(this@MainActivity, settings),
                            changed = organizer.changed.collectAsStateWithLifecycle().value,
                            onUndoCategory = organizer::undoCategory, onCategoryChangeShown = organizer::categoryChangeShown,
                            sortOrders = txnSort.orders.collectAsStateWithLifecycle().value, onSort = txnSort::set,
                            onAcceptSuggestion = organizer::acceptSuggestion, onDismissSuggestion = organizer::dismissSuggestion,
                            subscriptionActions = organizer.subscriptionActions,
                            onSuggestCategory = { screen = "suggest_category" },
                            onRestoreBackup = { screen = "backup" })
                    }
                }
            }
        }
    }

    @androidx.compose.runtime.Composable
    private fun SettingsPane(settings: AppSettings, onOpenScreen: (String) -> Unit) {
        var picking by rememberSaveable { mutableStateOf<SettingsTarget?>(null) }
        var share by remember { mutableStateOf(TelemetryInit.gate(this).switchOn) }
        val sims = remember { Sims.active(this) }
        SettingsScreen(
            settings, isXiaomiFamily = Build.MANUFACTURER.lowercase() in setOf("xiaomi", "redmi", "poco"),
            onChange = { new ->
                if (new.appLock != settings.appLock || new.financeLock != settings.financeLock) unlocker.authenticate(LockAction.Change(new)) else {
                    val was = Community.isOn(this, settings)
                    inbox.settings.save(new)
                    val now = Community.isOn(this, new)
                    if (was != now) Community.onChoice(this, now, "settings")
                    Community.schedule(this, new)
                    if (now && !was) lifecycleScope.launch { Community.refresh(this@MainActivity, new, force = true) }
                }
                // Turning the question on is useless as a pop-up without this, so offer it.
                if (new.askSpendCategory && !settings.askSpendCategory && !Settings.canDrawOverlays(this)) handle(SystemRequest.OverlaySettings)
            },
            onOpen = { target ->
                when (target) {
                    SettingsTarget.LANGUAGE -> openLanguageSettings()
                    SettingsTarget.PRIVACY_POLICY -> openPrivacyPolicy()
                    SettingsTarget.SHARED_DATA -> onOpenScreen("shared")
                    SettingsTarget.BLOCKED -> onOpenScreen("blocked")
                    SettingsTarget.BACKUP -> onOpenScreen("backup")
                    SettingsTarget.HELP_AND_SUPPORT -> onOpenScreen("help")
                    SettingsTarget.PERMISSION_BATTERY -> handle(if (Build.VERSION.SDK_INT >= 31) SystemRequest.BatteryAppDetails else SystemRequest.BatteryOptimizationList)
                    SettingsTarget.PERMISSION_XIAOMI_AUTOSTART -> handle(SystemRequest.XiaomiAutostart)
                    SettingsTarget.PERMISSION_XIAOMI_SHORTCUTS -> handle(SystemRequest.XiaomiPermissionEditor)
                    else -> picking = target
                }
            },
            shareUsage = share,
            onShareUsage = { on ->
                share = on
                TelemetryInit.setChoice(this, if (on) ConsentChoice.ALLOWED else ConsentChoice.DENIED)
            },
            shareCategories = Community.isOn(this, settings),
            sharedMark = { com.mecres.smsorganizer.messages.CommunityMark(com.mecres.smsorganizer.model.CategoryOrigin.SHARED, size = 20.dp, decorative = true) },
            community = { CommunityRow({ Community.lastRefresh(this) }) { force -> Community.refresh(this, inbox.settings.settings.value, force) } },
            scheduled = {
                val items by scheduled.items.collectAsStateWithLifecycle()
                com.mecres.smsorganizer.schedule.ScheduleSettingsRows(schedule, com.mecres.smsorganizer.schedule.ScheduleMatch.forList(items).size) { onOpenScreen("scheduled") }
            },
            simSlots = sims.associate { it.subId to it.slot },
            hidden = buildSet {
                add("household")
                if (Build.VERSION.SDK_INT < 33) add("language")
                if (sims.size < 2) add("default_sim")
            },
        )
        val save = inbox.settings::save
        val choices: Pair<String, List<Triple<String, Boolean, AppSettings>>>? = when (picking) {
            SettingsTarget.THEME -> "set_theme" to ThemeMode.entries.map {
                Triple(str(when (it) { ThemeMode.FOLLOW_PHONE -> "set_theme_follow"; ThemeMode.DARK -> "set_theme_dark"; ThemeMode.LIGHT -> "set_theme_light" }), it == settings.theme, settings.copy(theme = it))
            }
            SettingsTarget.DENSITY -> "set_display_size" to Density.entries.map {
                Triple(str(if (it == Density.COMFORTABLE) "set_comfortable" else "set_compact"), it == settings.density, settings.copy(density = it))
            }
            SettingsTarget.DEFAULT_FILTER -> "set_default_filter" to MessageFilter.entries.map {
                Triple(str("chip_" + it.analyticsName), it == settings.defaultFilter, settings.copy(defaultFilter = it))
            }
            SettingsTarget.VOICE_SPEED -> "set_voice_speed" to VoiceSpeed.entries.map { Triple(it.label, it == settings.voiceSpeed, settings.copy(voiceSpeed = it)) }
            SettingsTarget.DEFAULT_SIM -> "set_sim_sending" to (
                listOf(Triple(str("set_sim_ask"), settings.defaultSim == DefaultSim.AskEveryTime, settings.copy(defaultSim = DefaultSim.AskEveryTime))) +
                    sims.map { Triple("${str("set_sim_n", it.slot + 1)} · ${it.name}", settings.defaultSim == DefaultSim.Fixed(it.subId), settings.copy(defaultSim = DefaultSim.Fixed(it.subId))) }
                )
            SettingsTarget.OTP_AUTO_DELETE -> "set_otp_delete" to OtpAutoDelete.entries.map {
                val key = when (it) { OtpAutoDelete.OFF -> "common_off"; OtpAutoDelete.HOUR_1 -> "set_otp_delete_1h"; OtpAutoDelete.HOURS_24 -> "set_otp_delete_24h"; OtpAutoDelete.DAYS_7 -> "set_otp_delete_7d" }
                Triple(str(key), it == settings.otpAutoDelete, settings.copy(otpAutoDelete = it))
            }
            SettingsTarget.LOCK_SCREEN -> "set_lock_previews" to LockScreenPreview.entries.map {
                val key = when (it) { LockScreenPreview.SHOW_ALL -> "set_prev_all"; LockScreenPreview.HIDE_OTPS -> "set_prev_otp"; LockScreenPreview.HIDE_ALL -> "set_prev_none" }
                Triple(str(key), it == settings.lockScreenPreview, settings.copy(lockScreenPreview = it))
            }
            else -> null
        }
        if (choices != null) {
            ChoiceDialog(str(choices.first), choices.second.map { it.first to it.second }, onPick = { save(choices.second[it].third); picking = null }, onDismiss = { picking = null })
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
        } catch (e: ActivityNotFoundException) { ErrorReport.report("MainActivity.1", e);
            // A phone maker removed the screen: fall back to App info, which every phone has.
            reporting("MainActivity.2") { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }
            r != SystemRequest.SmsRole
        }
    }

    /** Android 13+ has a per-app language screen. Older phones: TODO(M2) in-app picker (AppCompatDelegate). */
    private fun openLanguageSettings() {
        if (Build.VERSION.SDK_INT >= 33) {
            reporting("MainActivity.3") { startActivity(Intent(Settings.ACTION_APP_LOCALE_SETTINGS, Uri.parse("package:$packageName"))) }
        }
    }
}
