package com.mecres.smsorganizer

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.mecres.core.common.Money
import com.mecres.smsorganizer.data.SmsDatabase
import com.mecres.smsorganizer.finance.Budget
import com.mecres.smsorganizer.finance.BudgetEngine
import com.mecres.smsorganizer.finance.BudgetScope
import com.mecres.smsorganizer.finance.Categorizer
import com.mecres.smsorganizer.finance.Direction
import com.mecres.smsorganizer.finance.SpendCategory
import com.mecres.smsorganizer.finance.Txn
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout

/** One notice when a month's spending reaches 80% of a limit, and one at 100%. */
object BudgetAlerts {
    private const val CHANNEL = "budgets"
    private const val TIMEOUT_MILLIS = 30_000L

    /** Two workers checking at once must not both send. */
    private val running = Mutex()

    /** A check that hangs is given up after [TIMEOUT_MILLIS], which frees the lock for the next one. */
    @SuppressLint("MissingPermission")
    suspend fun check(context: Context, db: SmsDatabase, now: Long = System.currentTimeMillis()) = running.withLock {
        withTimeout(TIMEOUT_MILLIS) {
            val manager = NotificationManagerCompat.from(context)
            if (!manager.areNotificationsEnabled()) return@withTimeout
            val budgets = db.financeDao().budgets().first()
            if (budgets.isEmpty()) return@withTimeout
            val zone = ZoneId.systemDefault()
            val month = YearMonth.from(Instant.ofEpochMilli(now).atZone(zone))
            val from = month.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val txns = db.financeDao().txns(from, Long.MAX_VALUE).first().map {
                Txn(it.id, it.accountId, it.postedAt, Money(it.amountMinor, it.currency), Direction.valueOf(it.direction), it.merchantRaw, upiId = it.upiId, categoryId = it.categoryId)
            }
            val choices = db.financeDao().merchants().first().mapNotNull { m -> m.categoryId?.let { m.nameNorm to it } }.toMap()
            val spending = Categorizer(choices).spending(txns)
            val strings = ResourceStrings(context)
            val hideAmounts = context.getSharedPreferences("settings", Context.MODE_PRIVATE).getBoolean("finance_lock", false)
            for (row in budgets) {
                val budget = Budget(
                    row.id, BudgetScope.valueOf(row.scope), row.categoryId, Money(row.monthlyLimitMinor, row.currency),
                    row.alert80SentMonth?.let(YearMonth::parse), row.alert100SentMonth?.let(YearMonth::parse),
                )
                val spent = BudgetEngine.spentThisMonth(budget, spending, month, zone)
                val due = BudgetEngine.alertsDue(budget, spent, month)
                if (due.isEmpty()) continue
                context.getSystemService(NotificationManager::class.java)
                    .createNotificationChannel(NotificationChannel(CHANNEL, strings.get("fin_budget"), NotificationManager.IMPORTANCE_DEFAULT))
                val open = PendingIntent.getActivity(
                    context, 2,
                    Intent(context, MainActivity::class.java).putExtra(OrganizerWork.EXTRA_TAB, "finance").addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
                fun base() = NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_stat_message).setContentIntent(open).setAutoCancel(true)
                val name = strings.get(SpendCategory.of(budget.categoryId)?.let { "fin_cat_${it.key}" } ?: "budget_overall")
                val notice = base().setContentTitle("$name · ${strings.get("fin_alert_pct", due.single().percent)}")
                    .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                    .setPublicVersion(base().setContentTitle(strings.get("fin_budget")).build())
                // With Finance locked, amounts stay behind the lock.
                if (!hideAmounts) notice.setContentText(strings.get("fin_of_limit", moneyText(spent.amountMinor, spent.currency).orEmpty(), moneyText(row.monthlyLimitMinor, row.currency).orEmpty()))
                manager.notify("budget", row.id.toInt(), notice.build())
                val sent = BudgetEngine.markSent(budget, due, month)
                db.financeDao().markBudget(row.id, sent.alert80SentMonth?.toString(), sent.alert100SentMonth?.toString())
            }
        }
    }
}
