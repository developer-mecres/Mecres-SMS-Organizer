package com.mecres.smsorganizer

import com.mecres.smsorganizer.telephony.MmsHealth
import com.mecres.smsorganizer.messages.VoiceState
import com.mecres.smsorganizer.messages.VideoControls
import com.mecres.smsorganizer.messages.VoiceControls
import android.content.pm.PackageManager
import android.Manifest
import com.mecres.smsorganizer.messages.megabytes
import com.mecres.core.common.reporting
import android.net.Uri
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.compose.BackHandler
import android.view.WindowManager
import androidx.compose.runtime.SideEffect
import javax.inject.Inject
import androidx.lifecycle.lifecycleScope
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.Dispatchers
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mecres.core.designsystem.MecresTheme
import com.mecres.core.ui.LocalStrings
import com.mecres.smsorganizer.messages.ComposeScreen
import com.mecres.smsorganizer.messages.SimDialog
import com.mecres.smsorganizer.model.Density
import com.mecres.smsorganizer.notifications.SmsNotifier
import com.mecres.smsorganizer.telephony.DefaultSmsRole
import dagger.hilt.android.AndroidEntryPoint

/**
 * New message, also for SEND / SENDTO from other apps (required for the default-SMS role). Exported: the intent
 * only fills the fields; a message leaves the phone only when the user taps Send here.
 */
@AndroidEntryPoint
class ComposeActivity : AppCompatActivity() {
    private val model: ComposeViewModel by viewModels()
    @Inject lateinit var lock: LockController
    @Inject lateinit var scheduled: com.mecres.smsorganizer.schedule.ScheduledSends
    @Inject lateinit var contactNames: com.mecres.smsorganizer.telephony.ContactNames
    private val schedule by lazy {
        com.mecres.smsorganizer.schedule.ScheduleController(this, scheduled, contactNames, lifecycleScope) {
            com.mecres.smsorganizer.schedule.ScheduleAlarm.permissionIntent(this)?.let(::startActivity)
        }
    }
    private val roleLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { model.onResume() }

    /** Asked the first time the microphone button is held; the next hold records. */
    private val microphone = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    private fun record() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) model.voice.start()
        else microphone.launch(Manifest.permission.RECORD_AUDIO)
    }

    private val contactsAccess = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) model.openPicker() else model.onContactsDenied()
    }

    private fun pickContacts() {
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) model.openPicker()
        else contactsAccess.launch(Manifest.permission.READ_CONTACTS)
    }

    private fun openAppSettings() {
        reporting("ComposeActivity.settings") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        }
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
        reporting("ComposeActivity.camera") { camera.launch(CameraShot.uri(this)) }
    }

    private fun photo() {
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) takePhoto()
        else cameraForPhoto.launch(Manifest.permission.CAMERA)
    }

    private fun film() {
        val missing = listOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO).filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) model.voice.startVideo() else cameraForVideo.launch(missing.toTypedArray())
    }

    private val camera = registerForActivityResult(ActivityResultContracts.TakePicture()) { taken -> if (taken) model.onPhoto(Uri.fromFile(CameraShot.file(this))) }
    private val photoPicker = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { model.onPhoto(it) }

    override fun onStart() {
        super.onStart()
        lock.onStart()
    }

    override fun onStop() {
        super.onStop()
        model.voice.release()
        lock.onStop(isChangingConfigurations)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.decorView.filterTouchesWhenObscured = true // no taps through another app's overlay
        model.prefill(intent)
        val strings = ResourceStrings(this)
        val unlocker = Unlocker(this, lock)
        setContent {
            CompositionLocalProvider(LocalStrings provides strings) {
                val look by model.settings.settings.collectAsStateWithLifecycle()
                val dark = isDark(look.theme)
                SystemBarIcons(window, dark)
                // Same as the main screen: with a lock on, stay out of screenshots and the recent apps list.
                SideEffect {
                    if (look.appLock || look.financeLock) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
                MecresTheme(dark = dark, compact = look.density == Density.COMPACT) {
                    Surface(color = MaterialTheme.colorScheme.background) {
                        val locked by lock.appLocked.collectAsStateWithLifecycle()
                        if (locked) {
                            Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                                LockScreen(strings.get("lock_title")) { unlocker.authenticate(LockAction.OpenApp) }
                            }
                            return@Surface
                        }
                        val state by model.state.collectAsStateWithLifecycle()
                        val to by model.to.collectAsState(Dispatchers.Main.immediate)
                        val body by model.body.collectAsState(Dispatchers.Main.immediate)
                        val sims by model.sims.pending.collectAsStateWithLifecycle()
                        val sent by model.sentThread.collectAsStateWithLifecycle()
                        LaunchedEffect(sent) { sent?.let(::openThread) }
                        val voiceState by model.voice.state.collectAsStateWithLifecycle(VoiceState())
                        val voice = VoiceControls(voiceState, ::record, model.voice::stop, { model.voice.clear() }, { model.voice.toggle(it) }, model.voice::cycleSpeed, VideoControls(::film, model.voice::preview, model.voice::toggle))
                        val draft by model.photo.preview.collectAsStateWithLifecycle(null)
                        val photoFailed by model.photoFailed.collectAsStateWithLifecycle()
                        val picker by model.picker.collectAsStateWithLifecycle()
                        val picks by com.mecres.smsorganizer.schedule.ScheduleController.picks.collectAsStateWithLifecycle()
                        BackHandler(enabled = picker != null) { model.closePicker() }
                        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                            ComposeScreen(
                                state.copy(to = to, body = body), onBack = ::finish, onTo = model::onTo, onPick = model::onPick, onBody = model::onBody,
                                onSend = {
                                    val key = com.mecres.smsorganizer.schedule.ScheduleController.draftKey(null)
                                    if (picks[key] != null) schedule.schedule(key, recipientsOf(to), body, model.photo.file, null, model.sims) { model.onBody(""); model.photo.clear(); finish() }
                                    else model.send()
                                },
                                schedule = schedule.controls(com.mecres.smsorganizer.schedule.ScheduleController.draftKey(null), picks),
                                onMakeDefault = { DefaultSmsRole.requestIntent(this@ComposeActivity)?.let(roleLauncher::launch) },
                                photo = draft?.image, photoSize = draft?.let { megabytes(it.bytes) }, onRemovePhoto = model::removePhoto,
                    voice = voice,
                    onCamera = ::photo,
                                onAttach = { photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                                notice = if (photoFailed) strings.get("mms_too_large") else mmsNotice(
                                    MmsHealth(this@ComposeActivity).notWorking(null), group = recipientsOf(to).size > 1,
                                    attaching = draft != null || voiceState.draft != null,
                                )?.let(strings::get),
                                picker = picker, onOpenPicker = ::pickContacts, onPicked = model::onPicked,
                                onClosePicker = model::closePicker, onOpenSettings = ::openAppSettings,
                            )
                        }
                        sims?.let { list ->
                            SimDialog(list.map { it.subId to "${strings.get("set_sim_n", it.slot + 1)} · ${it.name}" }, onPick = model.sims::pick, onDismiss = model.sims::dismiss)
                        }
                        com.mecres.smsorganizer.schedule.ScheduleOverlays(schedule)
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        model.onResume()
    }

    private fun openThread(threadId: Long) {
        startActivity(
            Intent(this, MainActivity::class.java).putExtra(SmsNotifier.EXTRA_THREAD, threadId)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
        finish()
    }
}
