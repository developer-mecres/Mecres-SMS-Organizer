package com.mecres.core.common

/** Time source; inject so tests can fix the time. */
fun interface Clock {
    fun nowMillis(): Long

    companion object {
        val System = Clock { java.lang.System.currentTimeMillis() }
    }
}
