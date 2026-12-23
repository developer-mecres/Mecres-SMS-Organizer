package com.mecres.smsorganizer

import android.content.Intent
import android.net.Uri

/** What another app (or our New message button) asked to write. It only fills the screen; nothing is sent. */
data class ComposeRequest(val to: String = "", val body: String = "") {
    companion object {
        private val SCHEMES = setOf("sms", "smsto", "mms", "mmsto")
        private const val MAX_BODY = 10_000

        fun parse(intent: Intent): ComposeRequest {
            val data: Uri = intent.data?.takeIf { it.scheme?.lowercase() in SCHEMES }
                ?: return ComposeRequest(body = text(intent, null))
            val part = data.encodedSchemeSpecificPart.orEmpty()
            val to = Uri.decode(part.substringBefore('?').trimStart('/'))
            val query = part.substringAfter('?', "").split('&').firstOrNull { it.startsWith("body=") }?.removePrefix("body=")
            return ComposeRequest(to, text(intent, query?.let(Uri::decode)))
        }

        private fun text(intent: Intent, fromUri: String?): String =
            (intent.getStringExtra("sms_body") ?: intent.getStringExtra(Intent.EXTRA_TEXT) ?: fromUri.orEmpty()).take(MAX_BODY)
    }
}
