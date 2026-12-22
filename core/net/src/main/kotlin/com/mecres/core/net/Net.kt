package com.mecres.core.net

import okhttp3.CertificatePinner
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import java.io.EOFException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.PortUnreachableException
import java.net.ProtocolException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import kotlin.random.Random

/**
 * Why a network call did not work. Offline review 2026-12-21 (REQUESTS.md O-01 to O-05).
 * Every network caller in the app maps its failure to one of these, so that "no network", "flaky network",
 * "captive portal" and "server busy" all end in a later retry and never in lost or duplicated data.
 */
enum class FailureKind(val transient: Boolean) {
    /** No route: airplane mode, no signal, DNS fails, Wi-Fi with no internet. */
    OFFLINE(true),
    /** Connect, read, write or whole-call timeout. */
    TIMEOUT(true),
    /** The connection broke part-way (flaky network, network switch, Wi-Fi to mobile). */
    CONNECTION_LOST(true),
    /** A Wi-Fi sign-in page answered instead of our server (redirect, HTML, or a TLS certificate that is not ours). */
    CAPTIVE_PORTAL(true),
    /** 408, 425, 429, 5xx. */
    SERVER_BUSY(true),
    /** The server says our clock is too far off (phone was offline, clock not synced). Retry after correcting. */
    CLOCK_SKEW(true),
    /** Access token expired or was revoked. Retry after refreshing the token; give up if refreshing fails. */
    AUTH(true),
    /** Any other 4xx: our request is wrong and repeating it will not help. */
    CLIENT_ERROR(false),
    /** The answer could not be understood (not a captive portal). */
    PROTOCOL(false),
}

sealed interface NetResult<out T> {
    data class Ok<T>(val value: T) : NetResult<T>
    data class Failed(val kind: FailureKind, val httpStatus: Int? = null, val retryAfterMillis: Long? = null) : NetResult<Nothing>
}

object FailureClassifier {
    /** Never includes the exception message: it can hold a URL, and only the type is useful anyway. */
    fun of(e: Throwable): FailureKind = when (e) {
        is UnexpectedHostException -> FailureKind.CLIENT_ERROR // our own refusal: retrying will not help
        is UnknownHostException, is ConnectException, is NoRouteToHostException, is PortUnreachableException -> FailureKind.OFFLINE
        is SocketTimeoutException -> FailureKind.TIMEOUT
        // A portal that intercepts HTTPS presents a certificate we do not trust.
        is SSLException -> FailureKind.CAPTIVE_PORTAL
        is InterruptedIOException -> FailureKind.TIMEOUT // OkHttp's callTimeout
        is EOFException, is SocketException, is ProtocolException -> FailureKind.CONNECTION_LOST
        is IOException -> FailureKind.CONNECTION_LOST
        else -> FailureKind.PROTOCOL
    }

    /** Maps an HTTP answer that is not a success. We never redirect, so a redirect means a sign-in page is in the way. */
    fun ofStatus(code: Int): FailureKind = when (code) {
        in 300..399 -> FailureKind.CAPTIVE_PORTAL
        401 -> FailureKind.AUTH
        408, 425, 429 -> FailureKind.SERVER_BUSY
        511 -> FailureKind.CAPTIVE_PORTAL // "Network Authentication Required"
        in 500..599 -> FailureKind.SERVER_BUSY
        else -> FailureKind.CLIENT_ERROR
    }

    /** Retry-After in seconds or as an HTTP date; anything else is ignored. Capped at 1 day. */
    fun retryAfterMillis(header: String?, nowMillis: Long): Long? {
        val h = header?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        h.toLongOrNull()?.let { return (it.coerceAtLeast(0) * 1000).coerceAtMost(MAX_RETRY_AFTER) }
        val date = runCatching { java.time.ZonedDateTime.parse(h, java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME) }.getOrNull() ?: return null
        return (date.toInstant().toEpochMilli() - nowMillis).coerceIn(0, MAX_RETRY_AFTER)
    }

    private const val MAX_RETRY_AFTER = 86_400_000L
}

object CaptivePortal {
    /**
     * True when a 2xx answer is not from our server: a sign-in page that answers every request with its own HTML.
     * Our server always answers JSON; model and backup bytes are checked by hash instead.
     */
    fun looksLikePortal(response: Response, expectJson: Boolean): Boolean {
        if (!expectJson) return false
        val type = response.header("Content-Type")?.lowercase() ?: return true
        return !type.startsWith("application/json")
    }
}

/**
 * Exponential backoff with full jitter (AWS architecture blog), so many phones coming back online at the same
 * moment do not all hit the server together. A server Retry-After is respected but never shortened.
 */
class Backoff(
    val baseMillis: Long = 30_000,
    val maxMillis: Long = 6 * 3_600_000L,
    private val random: Random = Random.Default,
) {
    init { require(baseMillis > 0 && maxMillis >= baseMillis) }

    /** [attempt] starts at 1. */
    fun delayMillis(attempt: Int, retryAfterMillis: Long? = null): Long {
        val exp = ceiling(attempt.coerceAtLeast(1))
        val jittered = if (exp <= 1) exp else random.nextLong(exp / 2, exp + 1) // half fixed, half random: never ~0
        return maxOf(jittered, retryAfterMillis ?: 0).coerceAtMost(maxOf(maxMillis, retryAfterMillis ?: 0))
    }

    /** The upper bound before jitter: base * 2^(attempt-1), capped, without overflow. */
    fun ceiling(attempt: Int): Long {
        val shift = (attempt - 1).coerceIn(0, 40)
        val v = baseMillis.toBigInteger().shiftLeft(shift)
        return if (v > maxMillis.toBigInteger()) maxMillis else v.toLong()
    }
}

/**
 * Retries inside one run (a worker run or an app-open refresh). Kept short on purpose: longer waits belong to
 * WorkManager's own backoff, which survives the app being killed and the phone restarting.
 */
class RetryPolicy(
    val maxAttempts: Int = 3,
    val backoff: Backoff = Backoff(baseMillis = 1_000, maxMillis = 8_000),
    /** Do not wait in-process longer than this for one retry; hand back to the scheduler instead. */
    val maxInlineWaitMillis: Long = 10_000,
) {
    init { require(maxAttempts >= 1) }

    suspend fun <T> run(sleep: suspend (Long) -> Unit = { kotlinx.coroutines.delay(it) }, block: suspend (attempt: Int) -> NetResult<T>): NetResult<T> {
        var attempt = 1
        while (true) {
            val r = block(attempt)
            if (r is NetResult.Ok || r !is NetResult.Failed || !r.kind.transient || attempt >= maxAttempts) return r
            // No network at all: trying again in a second will not help, and keeps the radio awake.
            if (r.kind == FailureKind.OFFLINE || r.kind == FailureKind.CAPTIVE_PORTAL) return r
            val wait = backoff.delayMillis(attempt, r.retryAfterMillis)
            if (wait > maxInlineWaitMillis) return r
            sleep(wait)
            attempt++
        }
    }
}

/**
 * The server's clock minus ours. A phone that was offline or in airplane mode can be minutes off, and signed
 * requests are refused when more than 5 minutes off. Learned from the server's `x-server-time` header.
 */
class ClockOffset(private val localNow: () -> Long = System::currentTimeMillis) {
    @Volatile var offsetMillis: Long = 0
        private set

    fun now(): Long = localNow() + offsetMillis

    /** Ignores values that cannot be right (before 2024 or more than a year away). */
    fun learn(serverMillis: Long?): Boolean {
        if (serverMillis == null || serverMillis < MIN_PLAUSIBLE) return false
        val off = serverMillis - localNow()
        if (kotlin.math.abs(off) > MAX_OFFSET) return false
        offsetMillis = off
        return true
    }

    companion object {
        private const val MIN_PLAUSIBLE = 1_704_067_200_000L // 2024-01-01
        private const val MAX_OFFSET = 366L * 86_400_000L
    }
}

/** How long one call may take. Values for our Worker match Mecres Security Advisor's core/network (2026-12-21). */
data class Timeouts(val connectMillis: Long, val readMillis: Long, val writeMillis: Long, val callMillis: Long) {
    companion object {
        /** Small JSON calls to our Worker: a portal or weak signal must not hold a job or a screen for long. */
        val WORKER = Timeouts(10_000, 15_000, 15_000, 20_000)
        /** 2 MiB backup chunks on a slow mobile link. */
        val UPLOAD = Timeouts(15_000, 30_000, 30_000, 120_000)
    }
}

class UnexpectedHostException(host: String) : IOException("Blocked request to a host that is not allowed: $host")

/**
 * Refuses any request to a host that is not on the list, before it leaves the phone. Added as an application and a
 * network interceptor, so no hop can reach another host (ported from Mecres Security Advisor core/network).
 */
class HostAllowlistInterceptor(allowed: Set<String>) : Interceptor {
    private val hosts = allowed.map { it.lowercase() }.toSet()
    fun isAllowed(host: String): Boolean = host.lowercase() in hosts

    override fun intercept(chain: Interceptor.Chain): Response {
        val host = chain.request().url.host
        if (!isAllowed(host)) throw UnexpectedHostException(host)
        return chain.proceed(chain.request())
    }
}

object HttpClients {
    /** Google hosts the backup talks to (Drive upload, token refresh). */
    val GOOGLE_HOSTS = setOf("www.googleapis.com", "oauth2.googleapis.com")

    /**
     * The base every client is built on. Redirects are not followed: we never redirect, so a redirect is a Wi-Fi
     * sign-in page, and following it would send our signed headers (or a 307's body) to a stranger. Tests use this
     * directly; the app uses [worker] or [google], which add the host allowlist.
     */
    fun create(builder: OkHttpClient.Builder = OkHttpClient.Builder(), timeouts: Timeouts = Timeouts.WORKER): OkHttpClient = builder
        .connectTimeout(timeouts.connectMillis, TimeUnit.MILLISECONDS)
        .readTimeout(timeouts.readMillis, TimeUnit.MILLISECONDS)
        .writeTimeout(timeouts.writeMillis, TimeUnit.MILLISECONDS)
        .callTimeout(timeouts.callMillis, TimeUnit.MILLISECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    /**
     * Our Cloudflare Worker only. [pins]: the intermediate CA key plus at least one backup CA (handoff S11;
     * CHECK AT BUILD: the real keys once the domain is set). Null only in debug builds.
     */
    fun worker(host: String, pins: List<String>?, timeouts: Timeouts = Timeouts.WORKER): OkHttpClient {
        val b = allowlisted(setOf(host))
        if (pins != null) {
            require(pins.size >= 2) { "Pin the intermediate CA and at least one backup CA" }
            b.certificatePinner(CertificatePinner.Builder().apply { pins.forEach { add(host, it) } }.build())
        }
        return create(b, timeouts)
    }

    /** Google Drive backup. Not pinned: Google rotates its certificates; the system trust store is used. */
    fun google(timeouts: Timeouts = Timeouts.UPLOAD): OkHttpClient = create(allowlisted(GOOGLE_HOSTS), timeouts)

    private fun allowlisted(hosts: Set<String>): OkHttpClient.Builder {
        val a = HostAllowlistInterceptor(hosts)
        return OkHttpClient.Builder().addInterceptor(a).addNetworkInterceptor(a)
    }
}
