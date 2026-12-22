package com.mecres.core.common

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * The app-wide scope for work started outside a screen (install receiver, unlock receiver,
 * app open, settings writes). A SupervisorJob alone doesn't stop a failure in one of these from
 * reaching the thread's crash handler and closing the app; this handler does. Background work
 * that fails is retried by its WorkManager job or on the next app open.
 * (Offline review, 2026-12-21: a failed scan from the install receiver could crash the app.)
 */
object AppScope {
    fun create(dispatcher: CoroutineDispatcher = Dispatchers.Default, onError: (Throwable) -> Unit = {}): CoroutineScope =
        CoroutineScope(SupervisorJob() + dispatcher + CoroutineExceptionHandler { _, e -> runCatching { onError(e) }.let { } })
}
