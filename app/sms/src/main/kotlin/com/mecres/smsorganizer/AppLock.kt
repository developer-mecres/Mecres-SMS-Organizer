package com.mecres.smsorganizer

import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withResumed
import com.mecres.core.common.AppLockPolicy
import com.mecres.core.ui.str
import com.mecres.smsorganizer.model.AppSettings
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** What the phone's own unlock (fingerprint or PIN) is being asked for. */
sealed interface LockAction {
    data object OpenApp : LockAction
    data object OpenFinance : LockAction
    /** Turning a lock on or off needs the same proof as opening it. */
    data class Change(val settings: AppSettings) : LockAction
}

/**
 * Which parts of the app are locked right now. Kept for the life of the process, so rotation does not lock again and
 * a restarted process starts locked. Thread safe.
 */
@Singleton
class LockController(
    private val settings: () -> AppSettings,
    private val save: (AppSettings) -> Unit,
    /** Time since boot: changing the phone's clock must not shorten the time away. */
    private val now: () -> Long,
) {
    @Inject constructor(store: SettingsStore) : this({ store.settings.value }, store::save, SystemClock::elapsedRealtime)

    private val policy = AppLockPolicy()
    private val app = MutableStateFlow(settings().appLock)
    private val finance = MutableStateFlow(false)
    val appLocked: StateFlow<Boolean> = app
    val financeOpen: StateFlow<Boolean> = finance
    private var leftAt: Long? = null
    /** Activities on screen. One starts before the previous one stops, so only the last stop means we left. */
    private var started = 0

    /** The action waiting for the unlock prompt's answer. */
    @Volatile var pending: LockAction? = null

    @Synchronized fun onStart() {
        started++
        if (policy.shouldLock(settings().appLock, coldStart = false, leftAt, now())) app.value = true
        leftAt = null
    }

    @Synchronized fun onStop(changingConfigurations: Boolean) {
        started = (started - 1).coerceAtLeast(0)
        if (changingConfigurations || started > 0) return
        // A second stop while locked or away must not restart the clock.
        if (leftAt == null) leftAt = now()
        finance.value = false
    }

    @Synchronized fun leftFinance() { finance.value = false }

    @Synchronized fun succeeded() {
        when (val action = pending) {
            LockAction.OpenApp -> app.value = false
            LockAction.OpenFinance -> finance.value = true
            is LockAction.Change -> save(settings().copy(appLock = action.settings.appLock, financeLock = action.settings.financeLock))
            null -> Unit
        }
        pending = null
    }

    @Synchronized fun cancelled() { pending = null }
}

/** Shown instead of the locked content. Asks once by itself; the button stays at the bottom for another try. */
@Composable
fun LockScreen(title: String, onUnlock: () -> Unit) {
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(Unit) { owner.lifecycle.withResumed { onUnlock() } }
    Column(Modifier.fillMaxSize().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.testTag("lock_title"))
            Text(str("lock_body"), Modifier.padding(top = 8.dp))
        }
        Button(onClick = onUnlock, modifier = Modifier.fillMaxWidth().testTag("unlock")) { Text(str("lock_unlock")) }
    }
}
