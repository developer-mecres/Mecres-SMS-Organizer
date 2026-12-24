package com.mecres.core.telemetry

import com.mecres.core.common.reporting
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

/** An answer from the relay. */
class HttpReply(val status: Int, val body: String)

/** One POST to the relay; null when nothing came back. */
fun interface RelayHttp {
    fun post(path: String, body: String): HttpReply?
}

/**
 * The Mecres support relay: rules and request bodies. Pure JVM. Nothing here logs: the email,
 * message, ticket id and token must never reach a log, crash report or analytics.
 */
object SupportRelay {
    const val RELAY_BASE = "https://support-api.mecres.com"
    const val MAX_MESSAGE = 2000
    const val MAX_EMAIL = 200
    const val MAX_OS = 80
    private const val TIMEOUT_MS = 15_000
    private const val MAX_REPLY_BYTES = 256 * 1024

    enum class Problem { EMPTY, TOO_LONG, NEED_EMAIL, BAD_EMAIL }

    /** Both are judged trimmed. */
    fun check(message: String, email: String): Problem? {
        val m = message.trim()
        val e = email.trim()
        return when {
            m.isEmpty() -> Problem.EMPTY
            m.length > MAX_MESSAGE -> Problem.TOO_LONG
            e.isEmpty() -> Problem.NEED_EMAIL
            !isPlausibleEmail(e) -> Problem.BAD_EMAIL
            else -> null
        }
    }

    fun isPlausibleEmail(s: String): Boolean {
        if (s.length > MAX_EMAIL || s.any { it.isWhitespace() } || ".." in s || s.count { it == '@' } != 1) return false
        val user = s.substringBefore('@')
        val host = s.substringAfter('@')
        return user.isNotEmpty() && '.' in host && !host.startsWith('.') && !host.endsWith('.')
    }

    /** `POST /v1/support`. */
    fun createBody(app: String, message: String, email: String, version: String, requestId: String, os: String): String =
        """{"app":${quote(app)},"message":${quote(message.trim())},"email":${quote(email.trim())},""" +
            """"version":${quote(version.take(40))},"os":${quote(os.take(MAX_OS))},"platform":"android","request_id":${quote(requestId)}}"""

    /** `POST /v1/tickets`, 1 to 20 tickets. */
    fun listBody(tickets: List<StoredTicket>): String =
        tickets.take(SupportData.MAX_LIST).joinToString(",", """{"tickets":[""", "]}") {
            """{"id":${quote(it.id)},"token":${quote(it.token)},"number":${it.number}}"""
        }

    /** `POST /v1/tickets/messages`. */
    fun messagesBody(id: String, token: String): String = """{"id":${quote(id)},"token":${quote(token)}}"""

    private fun quote(s: String): String = buildString {
        append('"')
        for (c in s) when {
            c == '"' -> append("\\\"")
            c == '\\' -> append("\\\\")
            c == '\n' -> append("\\n")
            c == '\r' -> append("\\r")
            c == '\t' -> append("\\t")
            c < ' ' -> append("\\u").append(c.code.toString(16).padStart(4, '0'))
            else -> append(c)
        }
        append('"')
    }

    /** Blocking; call off the main thread. No automatic retry and no redirects. */
    val http = RelayHttp { path, body ->
        reporting("SupportRelay.1") {
            val c = URL(RELAY_BASE + path).openConnection() as HttpURLConnection
            try {
                c.requestMethod = "POST"
                c.connectTimeout = TIMEOUT_MS
                c.readTimeout = TIMEOUT_MS
                c.instanceFollowRedirects = false
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                val status = c.responseCode
                val stream = if (status < 400) c.inputStream else c.errorStream
                val out = ByteArrayOutputStream()
                stream?.use { input ->
                    val buffer = ByteArray(8192)
                    while (out.size() <= MAX_REPLY_BYTES) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                    }
                }
                if (out.size() > MAX_REPLY_BYTES) null else HttpReply(status, out.toString("UTF-8"))
            } finally {
                c.disconnect()
            }
        }.getOrNull()
    }
}
