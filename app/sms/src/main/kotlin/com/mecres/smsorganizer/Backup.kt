package com.mecres.smsorganizer

import com.mecres.core.telemetry.TelemetryEvent
import com.mecres.core.common.ErrorReport
import com.mecres.core.common.reporting
import android.content.Context
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mecres.core.ui.str
import com.mecres.smsorganizer.backup.BackupException
import com.mecres.smsorganizer.telephony.DefaultSmsRole
import com.mecres.smsorganizer.telephony.MessageBackup
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

private const val MIN_PASSPHRASE = 8

/** What to tell the user: a string key and, for counts, its number. */
data class BackupStatus(val working: Boolean = false, val message: String? = null, val count: Int = 0)

@HiltViewModel
class BackupViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val backup: MessageBackup,
) : ViewModel() {
    private val state = MutableStateFlow(BackupStatus())
    val status: StateFlow<BackupStatus> = state

    /** Held only while the system file picker is open. */
    private var passphrase: CharArray? = null

    val isDefault: Boolean get() = DefaultSmsRole.isHeld(context)

    fun prepare(value: String) { passphrase = value.toCharArray(); state.value = BackupStatus() }

    fun save(uri: Uri?) = run(uri, "backup_saved") { target, pass ->
        try {
            context.contentResolver.openOutputStream(target, "wt")!!.use { backup.export(it, pass) }
        } catch (e: Exception) { ErrorReport.report("Backup.1", e);
            // A half-written file must not be left looking like a backup.
            reporting("Backup.2") { android.provider.DocumentsContract.deleteDocument(context.contentResolver, target) }
            throw e
        }
    }

    fun restore(uri: Uri?) = run(uri, "backup_restored") { source, pass ->
        backup.restore({ context.contentResolver.openInputStream(source)!! }, pass).also { OrganizerWork.read(context, newMessage = true) }
    }

    private fun run(uri: Uri?, done: String, block: suspend (Uri, CharArray) -> Int) {
        val pass = passphrase ?: return
        passphrase = null
        if (uri == null) return pass.fill(' ')
        state.value = BackupStatus(working = true)
        viewModelScope.launch {
            state.value = try {
                val count = block(uri, pass)
                if (done == "backup_saved") Analytics.track(TelemetryEvent.BACKUP_ENABLED)
                BackupStatus(message = done, count = count)
            } catch (e: CancellationException) {
                throw e
            } catch (e: BackupException.WrongPassphrase) {
                BackupStatus(message = "backup_wrong_pass")
            } catch (e: BackupException) { ErrorReport.report("Backup.3", e);
                BackupStatus(message = "backup_damaged")
            } catch (e: Exception) { ErrorReport.report("Backup.4", e);
                BackupStatus(message = "backup_failed")
            } catch (e: OutOfMemoryError) { ErrorReport.report("Backup.5", e);
                BackupStatus(message = "backup_failed")
            } finally {
                pass.fill(' ')
            }
        }
    }
}

/** The text and fields scroll; both actions stay above the keyboard. */
@Composable
fun BackupScreen(
    status: BackupStatus, isDefault: Boolean, onBack: () -> Unit, onBackUp: (String) -> Unit, onRestore: (String) -> Unit,
    /** Android's own backup of the user's choices (AutoBackup), on by default. */
    googleBackupOn: Boolean = true,
    onGoogleBackup: (Boolean) -> Unit = {},
) {
    var passphrase by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    val ready = isDefault && !status.working
    Column(Modifier.fillMaxSize().imePadding()) {
        TextButton(onClick = onBack) { Text(str("common_back")) }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Text(str("backup_title"), style = MaterialTheme.typography.headlineSmall)
            Text(str("backup_file_body"), Modifier.padding(top = 8.dp))
            if (!isDefault) Text(str("perm_set_default"), Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.error)
            PassphraseField(passphrase, "backup_pass", "backup_pass") { passphrase = it }
            PassphraseField(again, "backup_pass_again", "backup_pass_again") { again = it }
            Text(str("backup_pass_hint"), style = MaterialTheme.typography.bodySmall)
            // Uninstall can keep the app's data (hasFragileUserData); a backup file still covers a reset or a new phone.
            Text(str("backup_keep_data"), Modifier.padding(top = 16.dp).testTag("backup_keep_data"), style = MaterialTheme.typography.bodySmall)
            Row(Modifier.fillMaxWidth().padding(top = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(str("google_backup_title"), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                Switch(checked = googleBackupOn, onCheckedChange = onGoogleBackup, modifier = Modifier.testTag("google_backup_switch"))
            }
            Text(str("google_backup_body"), Modifier.padding(top = 4.dp).testTag("google_backup_body"), style = MaterialTheme.typography.bodySmall)
        }
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            if (status.working) {
                CircularProgressIndicator()
                Text(str("backup_working"))
            }
            status.message?.let {
                Text(if (it == "backup_restored") str(it, status.count) else str(it), Modifier.testTag("backup_message"))
            }
            Button(
                onClick = { onBackUp(passphrase) }, enabled = ready && passphrase.length >= MIN_PASSPHRASE && passphrase == again,
                modifier = Modifier.fillMaxWidth().testTag("backup_now"),
            ) { Text(str("backup_now")) }
            OutlinedButton(onClick = { onRestore(passphrase) }, enabled = ready && passphrase.isNotEmpty(), modifier = Modifier.fillMaxWidth().testTag("backup_restore")) {
                Text(str("backup_restore"))
            }
        }
    }
}

@Composable
private fun PassphraseField(value: String, label: String, tag: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value, onChange, Modifier.fillMaxWidth().padding(top = 12.dp).testTag(tag), label = { Text(str(label)) }, singleLine = true,
        visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
    )
}
