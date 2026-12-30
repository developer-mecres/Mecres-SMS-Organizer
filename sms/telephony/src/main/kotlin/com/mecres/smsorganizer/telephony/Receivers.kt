package com.mecres.smsorganizer.telephony

import com.mecres.core.common.ErrorReport
import com.mecres.core.common.reporting
import android.app.Service
import android.app.role.RoleManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.provider.BlockedNumberContract
import android.provider.Telephony
import android.util.Log
import com.mecres.core.common.AppScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

object DefaultSmsRole {
    /** Android 10+: the role, exactly as before. Android 8 and 9 have no RoleManager (docs/legacy-android-8-9.md, L-01). */
    fun isHeld(context: Context): Boolean =
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) LegacyDefaultSms.isDefault(context)
        else context.getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_SMS) == true

    /** The role, or just the permission to read: enough to show messages, never to send or change them. */
    fun canRead(context: Context): Boolean =
        isHeld(context) || context.checkSelfPermission(android.Manifest.permission.READ_SMS) == android.content.pm.PackageManager.PERMISSION_GRANTED

    /** Shown from the onboarding row "Default SMS app" (handoff 4). Android 8 and 9: the system's "Change SMS app?" (L-02). */
    fun requestIntent(context: Context): Intent? =
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) LegacyDefaultSms.requestIntent(context)
        else context.getSystemService(RoleManager::class.java)?.takeIf { it.isRoleAvailable(RoleManager.ROLE_SMS) }
            ?.createRequestRoleIntent(RoleManager.ROLE_SMS)
}

/** Incoming SMS. goAsync() and finish within 10 s; slow work goes to ParseWorker (handoff 6). */
class SmsDeliverReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_DELIVER_ACTION) return
        val pending = goAsync()
        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return pending.finish()
        val subId = intent.getIntExtra("android.telephony.extra.SUBSCRIPTION_INDEX", intent.getIntExtra("subscription", -1)).takeIf { it >= 0 }
        val address = messages.firstOrNull()?.displayOriginatingAddress ?: return pending.finish()
        val body = messages.joinToString("") { it.displayMessageBody ?: "" }
        val sentAt = messages.first().timestampMillis
        scope.launch {
            try {
                withTimeout(9_000) {
                    val blocked = reporting("Receivers.1") { BlockedNumberContract.isBlocked(context, address) }.getOrDefault(false)
                    when (IngestPolicy.decide(DefaultSmsRole.isHeld(context), blocked)) {
                        IngestDecision.STORE -> IngestPipelineEntry.ingest(context, address, body, sentAt, subId)
                        IngestDecision.DROP, IngestDecision.IGNORE_NOT_DEFAULT -> Unit
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) { ErrorReport.report("Receivers.2", e);
                // An uncaught error here would crash the app process. Nothing personal is logged (only the type).
                Log.e("SmsDeliverReceiver", "ingest failed: ${e.javaClass.simpleName}")
            } finally {
                pending.finish()
            }
        }
    }

    /** AppScope: a failure that escapes the try below still cannot reach the crash handler (ported from Security Advisor). */
    private companion object { val scope = AppScope.create(Dispatchers.IO) { e -> Log.e("SmsDeliverReceiver", "ingest failed: ${e.javaClass.simpleName}") } }
}

/** MMS notification: a WAP push that says where to download the message. */
class WapPushReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.WAP_PUSH_DELIVER_ACTION) return
        val data = intent.getByteArrayExtra("data")?.takeIf { it.size <= 64 * 1024 } ?: return
        val subId = intent.getIntExtra("android.telephony.extra.SUBSCRIPTION_INDEX", intent.getIntExtra("subscription", -1)).takeIf { it >= 0 }
        val pending = goAsync()
        scope.launch {
            try {
                withTimeout(9_000) { MmsTransport(context.applicationContext).onPush(data, subId) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) { ErrorReport.report("Receivers.3", e);
                Log.e("WapPushReceiver", "push failed: ${e.javaClass.simpleName}")
            } finally {
                pending?.finish()
            }
        }
    }

    private companion object { val scope = AppScope.create(Dispatchers.IO) { e -> Log.e("WapPushReceiver", "push failed: ${e.javaClass.simpleName}") } }
}

/** Quick reply to an incoming call ("Can't talk now"). Only the system can start it (manifest permission). */
class RespondViaMessageService : Service() {
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val text = intent?.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
        val numbers = intent?.data?.schemeSpecificPart?.substringBefore('?')?.split(',', ';').orEmpty().filter { it.isNotBlank() }
        if (intent?.action != "android.intent.action.RESPOND_VIA_MESSAGE" || text.isBlank() || numbers.isEmpty()) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        val sims = Sims.active(this)
        val asked = intent.getIntExtra("android.telephony.extra.SUBSCRIPTION_INDEX", -1)
        val subId = asked.takeIf { a -> sims.any { it.subId == a } } ?: sims.singleOrNull()?.subId
        scope.launch {
            try {
                numbers.forEach { SmsSender(applicationContext).send(it, text, subId) }
            } finally {
                stopSelf(startId)
            }
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private companion object { val scope = AppScope.create(Dispatchers.IO) { e -> Log.e("RespondViaMessage", "send failed: ${e.javaClass.simpleName}") } }
}
