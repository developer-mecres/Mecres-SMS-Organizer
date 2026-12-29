package com.mecres.smsorganizer.backup

import android.app.backup.BackupAgent
import android.app.backup.BackupDataInput
import android.app.backup.BackupDataOutput
import android.app.backup.FullBackupDataOutput
import android.os.ParcelFileDescriptor
import com.mecres.smsorganizer.AutoBackup
import com.mecres.smsorganizer.data.AppDatabase
import com.mecres.smsorganizer.telephony.UserDataBackup
import com.mecres.smsorganizer.telephony.UserDataCodec
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/**
 * Android's Auto Backup (full backup only) with one step added: the record of the user's own choices is written just
 * before Android copies the files the rules name, and deleted right after (docs/auto-backup.md). Android may run this
 * without the app's own Application class (restricted mode), so it builds what it needs itself and uses no Hilt.
 * Key/value backup is not used (fullBackupOnly).
 */
class UserDataBackupAgent : BackupAgent() {
    override fun onBackup(oldState: ParcelFileDescriptor?, data: BackupDataOutput?, newState: ParcelFileDescriptor?) = Unit
    override fun onRestore(data: BackupDataInput?, appVersionCode: Int, newState: ParcelFileDescriptor?) = Unit

    override fun onFullBackup(data: FullBackupDataOutput) {
        val context = this
        AutoBackup.runBackup(context, build = {
            runBlocking { withTimeout(BUILD_LIMIT_MS) { UserDataCodec.encode(UserDataBackup(context, AppDatabase(context)).build()) } }
        }) { super.onFullBackup(data) }
    }

    private companion object { const val BUILD_LIMIT_MS = 60_000L }
}
