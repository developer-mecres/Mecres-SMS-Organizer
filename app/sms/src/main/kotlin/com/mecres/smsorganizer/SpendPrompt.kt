package com.mecres.smsorganizer

import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.LocalGroceryStore
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Receipt
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MedicalServices
import androidx.compose.material.icons.filled.Flight
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.BeachAccess
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.ChildCare
import androidx.compose.material.icons.filled.CardGiftcard
import androidx.compose.material.icons.filled.RequestQuote
import androidx.compose.material.icons.filled.LocalAtm
import androidx.compose.material.icons.filled.Spa
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.Pets
import androidx.compose.material.icons.filled.BusinessCenter
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.VisibilityOff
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

internal const val SPEND_CHANNEL = "spend"
private const val ADDRESS = "address"
private const val BODY = "body"
private const val SENT = "sent"
private const val DISPUTE = "dispute"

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
                        // Any spelling of a vendor the user already gave a category counts.
                        if (db != null && CategoryChoices.isChosen(db, txn)) return@withTimeout
                        val now = settings.settings.value
                        val others = Community.categories(app).value.orEmpty()
                        val decision = SpendAsk.decide(
                            // Already known from other users: it is tracked without asking.
                            known = Community.isOn(app, now) && (listOf(txn.merchantRaw, txn.upiId).any { n -> Community.cleanName(n)?.let(others::containsKey) == true } ||
                                txn.upiId?.lowercase()?.let(others::containsKey) == true),
                            question = Community.vendorQuestion(app, now, txn.merchantRaw, txn.upiId, Community.rail(body, txn.upiId)),
                            tryAsk = { key -> Community.asks(app).tryAsk(key, System.currentTimeMillis()) },
                        )
                        if (decision != SpendAsk.Decision.SKIP) SpendAsk.show(app, address, body, sentAt, txn, dispute = decision == SpendAsk.Decision.DISPUTE)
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
    enum class Decision { SKIP, ASK, DISPUTE }

    /**
     * Whether to ask about a payment whose payee has no category on this phone (Arif, 29 Dec 2026):
     * - the community disputes the shop: ask with the counts, within the 3 questions a day, never twice;
     * - otherwise a shop the community agreed on ([known]) is filed without asking;
     * - otherwise (nobody answered yet, or an open question) ask as before: the answer is also the community's vote.
     * A dispute that cannot be asked today falls back to the same rule as if there were no dispute.
     */
    fun decide(known: Boolean, question: Pair<String, com.mecres.smsorganizer.parse.community.CommunityQuestion>?, tryAsk: (String) -> Boolean): Decision = when {
        question != null && question.second.disputed && question.second.counts.isNotEmpty() && tryAsk(question.first) -> Decision.DISPUTE
        known -> Decision.SKIP
        else -> Decision.ASK
    }

    fun show(context: Context, address: String, body: String, sentAt: Long, txn: Txn, dispute: Boolean = false) {
        val open = Intent(context, SpendPromptActivity::class.java).putExtra(ADDRESS, address).putExtra(BODY, body).putExtra(SENT, sentAt).putExtra(DISPUTE, dispute)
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
    private var dispute by mutableStateOf<List<Pair<SpendCategory, Int>>?>(null)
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
                    txn?.let { SpendQuestion(it, onPick = ::choose, onLater = ::finish, shares = Community.isOn(this, settings.settings.value), dispute = dispute) }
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
            val found = withContext(Dispatchers.IO) { detector.detect(address, body, sentAt, detector.storedAt(address, sentAt) ?: System.currentTimeMillis()) }
            dispute = if (found != null && from.getBooleanExtra(DISPUTE, false)) withContext(Dispatchers.IO) {
                Community.vendorQuestion(applicationContext, settings.settings.value, found.merchantRaw, found.upiId, Community.rail(body, found.upiId))
                    ?.second?.counts?.mapNotNull { (key, n) -> SpendCategory.entries.firstOrNull { it.key == key }?.let { it to n } }?.takeIf { it.isNotEmpty() }
            } else null
            txn = found
            if (found == null) finish()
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
                // Ignore and Transfer are for this one payment (the sender only suggests Transfer next time); a spending
                // category covers the vendor. The same rows, in one transaction, as the picker in Finance writes.
                (database.open() as? DbState.Ready)?.db?.let { CategoryChoices.apply(it, spent, category, SpendCategory.OTHER); BudgetAlerts.check(applicationContext, it) }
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

/** Full screen with large tiles, two to a row, so a category is easy to hit with a thumb. */
@Composable
internal fun SpendQuestion(txn: Txn, onPick: (SpendCategory) -> Unit, onLater: () -> Unit, shares: Boolean = false, dispute: List<Pair<SpendCategory, Int>>? = null) {
    val votes = dispute.orEmpty().toMap()
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.safeDrawingPadding().padding(16.dp).testTag("spend_prompt")) {
            Text(str("spend_title", SpendAsk.amount(txn.money)), style = MaterialTheme.typography.headlineMedium)
            txn.merchantRaw?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.titleMedium) }
            // A dispute names no answer first: it says people disagree, and each choice shows how many picked it.
            Text(str(if (votes.isEmpty()) "spend_ask" else "spend_dispute"), Modifier.padding(top = 8.dp, bottom = 12.dp).testTag("spend_question"), style = MaterialTheme.typography.bodyLarge)
            // Only the tiles scroll, so "Not now" is always on screen.
            BoxWithConstraints(Modifier.weight(1f)) {
                // The disputed choices first, most picked first; then every other money-out choice as usual. A disputed
                // category the app does not offer for money out (Income) is never shown.
                val rows = (dispute.orEmpty().map { it.first }.filter { it in SpendCategory.debitChoices } + SpendCategory.debitChoices.filter { it !in votes }).chunked(2)
                // The tiles share the height left by the notice, within a size that stays comfortable to tap.
                val height = ((maxHeight - (if (shares) NOTICE else 0.dp) - GAP * (rows.size - 1)) / rows.size).coerceIn(76.dp, 120.dp)
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(GAP)) {
                    // Read before choosing: what a tag shares. Never cut short.
                    if (shares) Text(str("fin_privacy_shared"), style = MaterialTheme.typography.bodySmall)
                    for (pair in rows) {
                        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(GAP)) {
                            for (category in pair) CategoryTile(category, Modifier.weight(1f).heightIn(min = height).fillMaxHeight(), votes[category]) { onPick(category) }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
            OutlinedButton(onClick = onLater, modifier = Modifier.fillMaxWidth().padding(top = 12.dp).heightIn(min = 56.dp).testTag("spend_later")) {
                Text(str("spend_later"), style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

private val GAP = 12.dp
private val NOTICE = 80.dp

@Composable
private fun CategoryTile(category: SpendCategory, modifier: Modifier, votes: Int? = null, onClick: () -> Unit) {
    FilledTonalButton(onClick, modifier.testTag("spend_${category.key}"), shape = MaterialTheme.shapes.large, contentPadding = PaddingValues(8.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon(category), null, Modifier.size(30.dp))
            Text(str("fin_cat_${category.key}"), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
            if (votes != null) Text(str("spend_chosen_by", votes), Modifier.testTag("spend_votes_${category.key}"), style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center)
        }
    }
}

private fun icon(category: SpendCategory): ImageVector = when (category) {
    SpendCategory.FOOD -> Icons.Filled.Restaurant
    SpendCategory.GROCERIES -> Icons.Filled.LocalGroceryStore
    SpendCategory.SHOPPING -> Icons.Filled.ShoppingBag
    SpendCategory.TRANSPORT -> Icons.Filled.DirectionsCar
    SpendCategory.BILLS -> Icons.Filled.Receipt
    SpendCategory.ENTERTAINMENT -> Icons.Filled.Movie
    SpendCategory.HEALTH -> Icons.Filled.MedicalServices
    SpendCategory.TRAVEL -> Icons.Filled.BeachAccess
    SpendCategory.HOUSING -> Icons.Filled.Home
    SpendCategory.LOANS_EMI -> Icons.Filled.AccountBalance
    SpendCategory.INSURANCE -> Icons.Filled.HealthAndSafety
    SpendCategory.EDUCATION -> Icons.Filled.School
    SpendCategory.CHILDREN -> Icons.Filled.ChildCare
    SpendCategory.GIFTS_DONATIONS -> Icons.Filled.CardGiftcard
    SpendCategory.TAXES_FEES -> Icons.Filled.RequestQuote
    SpendCategory.CASH_ATM -> Icons.Filled.LocalAtm
    SpendCategory.PERSONAL_CARE -> Icons.Filled.Spa
    SpendCategory.FITNESS -> Icons.Filled.FitnessCenter
    SpendCategory.PETS -> Icons.Filled.Pets
    SpendCategory.BUSINESS -> Icons.Filled.BusinessCenter
    SpendCategory.INVESTMENT -> Icons.Filled.ShowChart
    SpendCategory.INCOME -> Icons.Filled.Payments
    SpendCategory.IGNORE -> Icons.Filled.VisibilityOff
    SpendCategory.OTHER -> Icons.Filled.MoreHoriz
    SpendCategory.TRANSFER -> Icons.Filled.SwapHoriz
}
