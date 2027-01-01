package com.mecres.smsorganizer.data

import com.mecres.core.common.ErrorReport
import android.content.Context
import androidx.room.withTransaction
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import com.mecres.core.common.SelfHealingLock
import kotlinx.coroutines.withContext

sealed interface DbState {
    data class Ready(val db: SmsDatabase) : DbState
    /**
     * The data cannot be opened by this app again (key gone, file damaged, or kept data this version cannot migrate);
     * Try again cannot help. The user may restore a backup file or rebuild from the messages.
     */
    data object KeyLost : DbState
    /** Something else went wrong; worth trying again. */
    data object Failed : DbState
}

suspend fun <T> SmsDatabase.inTransaction(block: suspend () -> T): T = withTransaction(block)

/** The one way into the database. Messages and sending never depend on it. */
@Singleton
class AppDatabase(private val opener: () -> SmsDatabase, private val wipe: () -> Unit) {
    @Inject constructor(@ApplicationContext context: Context) : this({ DatabaseKey.open(context) }, { DatabaseKey.delete(context) })

    private val current = MutableStateFlow<DbState?>(null)
    val state: StateFlow<DbState?> = current
    private val lock = SelfHealingLock("database", limitMillis = 60_000)

    suspend fun open(): DbState = lock.withLock {
        (current.value as? DbState.Ready) ?: withContext(Dispatchers.IO) {
            try {
                DbState.Ready(opener())
            } catch (e: CancellationException) {
                throw e
            } catch (e: DatabaseKeyUnavailableException) { ErrorReport.report("AppDatabase.1", e);
                classify(e)
            } catch (e: Throwable) { ErrorReport.report("AppDatabase.2", e); // includes a native library that does not load
                classify(e)
            }
        }.also { current.value = it }
    }

    suspend fun reset(): DbState {
        lock.withLock { withContext(Dispatchers.IO) { wipe() }; current.value = null }
        return open()
    }

    companion object {
        /**
         * Whether a failure to open is for good ([DbState.KeyLost]) or may pass ([DbState.Failed]). Room's own messages
         * for a missing migration (kept data from a version this build cannot read, either way) and for a changed
         * schema without a new version are for good: retrying gives the same error every time.
         */
        internal fun classify(e: Throwable): DbState {
            if (e is DatabaseKeyUnavailableException) return DbState.KeyLost
            val m = e.message.orEmpty()
            return when {
                "not a database" in m -> DbState.KeyLost
                e is IllegalStateException && "migration from" in m && "was required but not found" in m -> DbState.KeyLost
                e is IllegalStateException && "Room cannot verify the data integrity" in m -> DbState.KeyLost
                else -> DbState.Failed
            }
        }
    }
}
