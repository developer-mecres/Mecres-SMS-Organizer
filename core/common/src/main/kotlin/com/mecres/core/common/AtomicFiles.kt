package com.mecres.core.common

import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.nio.file.AccessDeniedException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Puts a finished temporary file in place of the real one in one step, so a reader sees the old file or the new one,
 * never half of either. [File.renameTo] cannot do this everywhere: on Windows it fails when the target exists (found
 * 30 Dec 2026, a test that passes on Linux and Android failed on the owner's laptop), and the usual "delete, then
 * rename" leaves a moment with no file at all. Windows also refuses to replace a file while someone is reading it, so
 * a refused move is tried again for a short, bounded time (Android replaces it at once). Thread safe; the caller
 * serialises writers of one file.
 */
object AtomicFiles {
    private const val ATTEMPTS = 200
    private const val MAX_WAIT_MS = 10L

    /** Moves [tmp] over [target]. Throws [IOException] when it cannot; [tmp] is then removed. */
    fun replace(tmp: File, target: File) {
        try {
            var attempt = 1
            while (true) {
                try {
                    move(tmp, target)
                    return
                } catch (e: AccessDeniedException) {
                    if (attempt == ATTEMPTS) throw e
                    pause(minOf(attempt++.toLong(), MAX_WAIT_MS))
                }
            }
        } catch (e: IOException) {
            tmp.delete()
            throw e
        }
    }

    private fun move(tmp: File, target: File) {
        try {
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (e: AtomicMoveNotSupportedException) {
            // Another file system (rare on a phone): still replaces, just not in one step.
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun pause(millis: Long) {
        try {
            Thread.sleep(millis)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw InterruptedIOException("Interrupted while replacing a file").apply { initCause(e) }
        }
    }

    /** Writes [bytes] to a temporary file next to [target], then [replace]s it. */
    fun write(target: File, bytes: ByteArray) {
        target.parentFile?.mkdirs()
        val tmp = File(target.path + ".tmp")
        tmp.writeBytes(bytes)
        replace(tmp, target)
    }
}
