package com.mecres.smsorganizer

import androidx.compose.runtime.collectAsState
import android.app.KeyguardManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.provider.Telephony
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.lifecycleScope
import com.mecres.core.common.AppScope
import com.mecres.core.common.reporting
import com.mecres.core.designsystem.MecresTheme
import com.mecres.core.ui.LocalStrings
import com.mecres.core.ui.str
import com.mecres.smsorganizer.data.AppDatabase
import com.mecres.smsorganizer.data.DbState
import com.mecres.smsorganizer.data.MerchantEntity
import com.mecres.core.common.Money
import com.mecres.smsorganizer.finance.SpendCategory
import com.mecres.smsorganizer.finance.Txn
import com.mecres.smsorganizer.telephony.SpendDetector
import dagger.hilt.android.AndroidEntryPoint
import java.math.BigDecimal
import java.text.NumberFormat
import java.util.Currency
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

internal const val SPEND_CHANNEL = "spend"
private const val ADDRESS = "address"
private const val BODY = "body"
private const val SENT = "sent"

/**
 * Sees every incoming text, as the SMS app or not (only the system can send this broadcast), and asks which category a
 * payment belongs to. Asks nothing when the setting is off or the payee was already given a category.
 */
@AndroidEntryPoint
class SpendReceiver : BroadcastReceiver() {
    @Inject lateinit var settings: SettingsStore
    @Inject lateinit var database: AppDatabase

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION || !settings.settings.value.askSpendCategory) return
        val parts = Telephony.Sms.Intents.getMessagesFromIntent(intent)
        val first = parts?.firstOrNull() ?: return
        val address = first.displayOriginatingAddress ?: return
        val body = parts.joinToString("") { it.displayMessageBody ?: "" }
        val sentAt = first.timestampMillis
        val app = context.applicationContext
        val pending = goAsync()
        scope.launch {
            try {
                reporting("SpendReceiver.1") {
                    withTimeout(9_000) {
                        val detector = SpendDetector(app)
                        val txn = detector.detect(address, body, sentAt, System.currentTimeMillis()) ?: return@withTimeout
                        val db = (database.open() as? DbState.Ready)?.db
                        val key = detector.choiceKey(txn)
                        if (db?.financeDao()?.merchants()?.first()?.any { it.nameNorm == key && it.categoryId != null } == true) return@withTimeout
                        val others = Community.categories(app).value.orEmpty()
                        // Already known from other users: it is tracked without asking.
                        if (Community.isOn(app, settings.settings.value) && (Community.cleanName(txn.merchantRaw)?.let(others::containsKey) == true || txn.upiId?.lowercase()?.let(others::containsKey) == true)) return@withTimeout
                        SpendAsk.show(app, address, body, sentAt, txn)
                    }
                }
            } finally {
                pending?.finish()
            }
        }
    }

    private companion object { val scope = AppScope.create(Dispatchers.IO) { } }
}

/** The pop-up over other apps, and a notification that stays for when the pop-up is not allowed or the phone is locked. */
internal object SpendAsk {
    fun show(context: Context, address: String, body: String, sentAt: Long, txn: Txn) {
        val open = Intent(context, SpendPromptActivity::class.java).putExtra(ADDRESS, address).putExtra(BODY, body).putExtra(SENT, sentAt)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        notify(context, open, id(sentAt), txn)
        val locked = context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
        // "Display over other apps" is what lets an app in the background open this.
        if (!locked && Settings.canDrawOverlays(context)) reporting("SpendAsk.1") { context.startActivity(open) }
    }

    fun id(sentAt: Long): Int = sentAt.hashCode()

    @android.annotation.SuppressLint("MissingPermission") // areNotificationsEnabled() is false without POST_NOTIFICATIONS
    private fun notify(context: Context, open: Intent, id: Int, txn: Txn) {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return
        val strings = ResourceStrings(context)
        context.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(SPEND_CHANNEL, strings.get("set_ask_category"), NotificationManager.IMPORTANCE_DEFAULT))
        val tap = PendingIntent.getActivity(context, id, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val title = strings.get("spend_title", amount(txn.money))
        fun base() = NotificationCompat.Builder(context, SPEND_CHANNEL).setSmallIcon(R.drawable.ic_stat_message)
        reporting("SpendAsk.2") {
            manager.notify(
                SPEND_CHANNEL, id,
                base().setContentTitle(title).setContentText(strings.get("spend_ask")).setContentIntent(tap).setAutoCancel(true)
                    // The amount stays off the lock screen.
                    .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(base().setContentTitle(strings.get("spend_ask")).build())
                    .build(),
            )
        }
    }

    fun amount(m: Money): String = reporting("SpendAsk.3") {
        val format = NumberFormat.getCurrencyInstance().apply { currency = Currency.getInstance(m.currency) }
        format.format(BigDecimal.valueOf(m.amountMinor, Currency.getInstance(m.currency).defaultFractionDigits.coerceAtLeast(0)))
    }.getOrDefault("${m.currency} ${m.amountMinor / 100.0}")
}

/** The question itself, as a small window over whatever the user was doing. */
@AndroidEntryPoint
class SpendPromptActivity : AppCompatActivity() {
    @Inject lateinit var settings: SettingsStore
    @Inject lateinit var database: AppDatabase
    private var txn by mutableStateOf<Txn?>(null)
    private val sharing = AppScope.create(Dispatchers.IO) { }
    private val detector by lazy { SpendDetector(applicationContext) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        read(intent)
        val strings = ResourceStrings(this)
        setContent {
            CompositionLocalProvider(LocalStrings provides strings) {
                val now by settings.settings.collectAsState()
                MecresTheme(dark = isDark(now.theme)) {
                    txn?.let { SpendQuestion(it, onPick = ::choose, onLater = ::finish, shares = Community.isOn(this, settings.settings.value)) }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        read(intent)
    }

    private fun read(from: Intent) {
        val address = from.getStringExtra(ADDRESS)
        val body = from.getStringExtra(BODY)
        if (address == null || body == null) return finish()
        val sentAt = from.getLongExtra(SENT, 0)
        lifecycleScope.launch {
            txn = withContext(Dispatchers.IO) { detector.detect(address, body, sentAt, detector.storedAt(address, sentAt) ?: System.currentTimeMillis()) }
            if (txn == null) finish()
        }
    }

    private fun choose(category: SpendCategory) {
        val asked = intent
        val address = asked.getStringExtra(ADDRESS) ?: return finish()
        val body = asked.getStringExtra(BODY) ?: return finish()
        val sentAt = asked.getLongExtra(SENT, 0)
        lifecycleScope.launch {
            reporting("SpendPrompt.1") {
                // Read again: by now the text is normally stored, and its time is what Finance will use.
                val spent = withContext(Dispatchers.IO) { detector.detect(address, body, sentAt, detector.storedAt(address, sentAt) ?: System.currentTimeMillis()) } ?: return@reporting
                val key = detector.choiceKey(spent)
                (database.open() as? DbState.Ready)?.db?.financeDao()?.putMerchant(MerchantEntity(nameNorm = key, display = spent.merchantRaw ?: key, categoryId = category.id))
                // Sent after the window closes, so the user never waits for the network.
                val app = applicationContext
                val now = settings.settings.value
                sharing.launch { Community.submit(app, now, spent.merchantRaw, spent.upiId, Community.rail(body, spent.upiId), category) }
            }
            NotificationManagerCompat.from(this@SpendPromptActivity).cancel(SPEND_CHANNEL, SpendAsk.id(sentAt))
            OrganizerWork.read(applicationContext, newMessage = true)
            finish()
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SpendQuestion(txn: Txn, onPick: (SpendCategory) -> Unit, onLater: () -> Unit, shares: Boolean = false) {
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(20.dp).testTag("spend_prompt")) {
            // Only the middle scrolls, so "Not now" is always on screen.
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                Text(str("spend_title", SpendAsk.amount(txn.money)), style = MaterialTheme.typography.titleLarge)
                txn.merchantRaw?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                Text(str("spend_ask"), Modifier.padding(top = 12.dp, bottom = 4.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (category in SpendCategory.entries) {
                        AssistChip(onClick = { onPick(category) }, label = { Text(str("fin_cat_${category.key}")) }, modifier = Modifier.testTag("spend_${category.key}"))
                    }
                }
            }
            if (shares) Text(str("set_share_categories_sub"), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
            TextButton(onClick = onLater, modifier = Modifier.align(Alignment.End).testTag("spend_later")) { Text(str("spend_later")) }
        }
    }
}
