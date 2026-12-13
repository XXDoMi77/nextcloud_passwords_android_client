package com.dominikdomotor.nextcloudpasswords.managers.network

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.webkit.URLUtil
import com.dominikdomotor.nextcloudpasswords.GF
import com.dominikdomotor.nextcloudpasswords.data.Domains
import com.dominikdomotor.nextcloudpasswords.data.FaviconThrottlePolicy
import com.dominikdomotor.nextcloudpasswords.dataclasses.passwords.Password
import com.dominikdomotor.nextcloudpasswords.managers.FaviconStore
import com.dominikdomotor.nextcloudpasswords.managers.StorageManager
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.min
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Downloads the server-rendered favicon for each password that does not have one cached.
 *
 * A fixed pool of [CONCURRENCY] workers shares one queue, which is what makes a first sync finish in a reasonable time:
 * each request is almost entirely spent waiting on the server, so fetching one at a time leaves the connection idle for
 * most of it. When the server rate limits the endpoint, [FaviconThrottlePolicy] decides how long everyone waits and how
 * many keep going; this class only reports what the server said and does as it is told.
 *
 * The rule that matters is that a rejection is not a failure. It costs the password no attempt and never abandons it,
 * because what the server refused was the moment, not the icon. The previous four-attempts-with-back-off budget was
 * spent entirely inside a single rate-limit window - 2, 4 and 8 seconds all land inside a window of ten or fifteen -
 * so a sync fetched a handful of icons and quietly gave up on the rest until the next one. Only a real answer counts
 * against a password: a non-2xx that is not a 429, an image that will not decode, or repeated timeouts.
 *
 * A failure for one password does not stop the batch. The original implementation called `executor.shutdownNow()` from
 * inside a worker on any non-2xx response, so a single missing icon cancelled every remaining download.
 */
@Singleton
class FaviconDownloader
@Inject
constructor(
    private val storageManager: StorageManager,
    private val faviconStore: FaviconStore,
    private val throttle: FaviconThrottlePolicy,
) {
    /** Fetches every missing favicon. Cancellable by the caller. */
    suspend fun downloadMissing() = coroutineScope {
        val server = storageManager.settings.value.server
        if (server.isBlank()) return@coroutineScope
        val token = storageManager.settings.value.token

        // Off the caller's thread: this is one file-existence check per password, and every caller runs in a view
        // model scope, so on a large account working out what is missing was itself a stutter on the main thread.
        val missing =
            withContext(Dispatchers.IO) { storageManager.passwords.value.filterNot { faviconStore.hasStored(it.id) } }
        if (missing.isEmpty()) return@coroutineScope

        throttle.beginRun()

        // Workers pulling from a shared cursor, rather than one coroutine per password each waiting on a permit: the
        // number of coroutines is then the number of requests actually in flight, whatever the size of the account.
        val next = AtomicInteger(0)
        val stopReported = AtomicBoolean(false)
        repeat(min(CONCURRENCY, missing.size)) { worker ->
            launch {
                while (true) {
                    // The extra workers stand down once the server has pushed back: against a window of a handful of
                    // requests, eight in flight is just eight rejections, and which of them are refused is arbitrary.
                    if (worker >= throttle.maxInFlight(CONCURRENCY)) return@launch
                    if (reportStopIfExhausted(stopReported)) return@launch
                    // Signed out, or into another account, since this run began. Carrying on would send a revoked
                    // token once per remaining password, and a server counts each of those as a failed login.
                    if (storageManager.settings.value.token != token) return@launch
                    val index = next.getAndIncrement()
                    if (index >= missing.size) return@launch
                    fetchWithRetry(server, missing[index])
                }
            }
        }
    }

    /** Says once, for the whole run, that the server never let anything through. */
    private fun reportStopIfExhausted(reported: AtomicBoolean): Boolean {
        if (!throttle.isExhausted()) return false
        if (reported.compareAndSet(false, true)) {
            GF.println(
                "Favicon sync stopped: rate limited with nothing getting through " +
                    "(the window looks like ${throttle.windowEstimateMillis()}ms); the rest follow on the next sync"
            )
        }
        return true
    }

    private suspend fun fetchWithRetry(server: String, password: Password) {
        var timeouts = 0
        while (timeouts < MAX_TIMEOUT_ATTEMPTS) {
            if (!awaitTurn()) return
            when (val outcome = fetch(server, password)) {
                is Outcome.Fetched -> {
                    throttle.onAccepted(System.currentTimeMillis())
                    faviconStore.put(password.id, outcome.bitmap)
                    return
                }
                // The server answered, it just has nothing to show for this password. That still used a slot.
                Outcome.Unavailable -> {
                    throttle.onAccepted(System.currentTimeMillis())
                    return
                }
                // Costs this password nothing. Everyone waits together instead, and it tries again afterwards.
                is Outcome.RateLimited -> throttle.onRateLimited(System.currentTimeMillis(), outcome.retryAfterMillis)
                // Worth one more go, because a timeout under load is usually not this icon's fault - but not worth
                // many, because each one costs the whole timeout in wall-clock time.
                Outcome.Timeout -> timeouts++
            }
        }
        GF.println("Giving up on the favicon for ${password.id}: timed out $timeouts times")
    }

    /**
     * Waits out any shared pause. False when the run has given up and this worker should stop.
     *
     * The jitter is what stops the pool rebuilding the burst that got it rejected: the pause is one deadline shared by
     * every worker, so without it they all resume on the same millisecond. Long pauses are slept through in slices so
     * cancellation is still observed promptly, and the deadline is re-read each time round because another worker may
     * have pushed it further back while this one slept.
     */
    private suspend fun awaitTurn(): Boolean {
        while (true) {
            if (throttle.isExhausted()) return false
            val wait = throttle.waitMillisBefore(System.currentTimeMillis())
            if (wait <= 0) return true
            if (wait > MAX_SINGLE_DELAY_MILLIS) {
                delay(MAX_SINGLE_DELAY_MILLIS)
            } else {
                delay(wait)
                delay(Random.nextLong(JITTER_MILLIS))
            }
        }
    }

    private suspend fun fetch(server: String, password: Password): Outcome =
        withContext(Dispatchers.IO) {
            val connection =
                runCatching { createAuthorizedConnection(faviconUrl(server, password), storageManager) }.getOrNull()
                    ?: return@withContext Outcome.Unavailable
            try {
                connection.requestMethod = "GET"
                connection.connectTimeout = TIMEOUT_MILLIS
                connection.readTimeout = TIMEOUT_MILLIS

                when (val status = connection.responseCode) {
                    in 200..299 -> {
                        val bytes = connection.inputStream.use { it.readBytes() }
                        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                        if (bitmap != null) Outcome.Fetched(bitmap) else Outcome.Unavailable
                    }
                    // 429 is the only status that means "not now". 503 is what the server app answers for any internal
                    // error on a request, so treating it as throttling used to pause every worker over one bad icon.
                    HTTP_TOO_MANY_REQUESTS ->
                        Outcome.RateLimited(retryAfterMillis(connection.getHeaderField("Retry-After")))
                    else -> {
                        GF.println("No favicon for ${password.id} (HTTP $status)")
                        Outcome.Unavailable
                    }
                }
            } catch (e: CancellationException) {
                // Cancellation is the caller abandoning the whole sync, not a failed icon; it has to propagate.
                throw e
            } catch (_: SocketTimeoutException) {
                Outcome.Timeout
            } catch (_: Exception) {
                // One unavailable icon must not abort the rest of the batch.
                Outcome.Unavailable
            } finally {
                connection.disconnect()
            }
        }

    /** `Retry-After` in seconds; the HTTP-date form is ignored. The policy decides how long is too long. */
    private fun retryAfterMillis(header: String?): Long? =
        header?.trim()?.toLongOrNull()?.takeIf { it >= 0 }?.times(1_000L)

    /** The server renders an icon for a domain, or a letter tile from the label when there is no usable URL. */
    private fun faviconUrl(server: String, password: Password): URL {
        val path = "$server/index.php/apps/passwords/api/1.0/service/favicon"
        return URL("$path/${faviconSubject(registrableDomain(password.url), password)}/32")
    }

    private fun registrableDomain(url: String): String? {
        if (url.isEmpty() || !URLUtil.isValidUrl(url)) return null
        return Domains.registrableDomain(runCatching { URI(url).host }.getOrNull())
    }

    private sealed interface Outcome {
        data class Fetched(val bitmap: Bitmap) : Outcome

        /** The server answered and there is no icon to be had. Do not retry. */
        data object Unavailable : Outcome

        /** The request never got an answer. Worth retrying, within reason. */
        data object Timeout : Outcome

        data class RateLimited(val retryAfterMillis: Long?) : Outcome
    }

    private companion object {
        /** Requests in flight while nothing is pushing back. The policy narrows this the moment something does. */
        const val CONCURRENCY = 8

        /** Tries per password, counting only timeouts. A rejection is not an attempt. */
        const val MAX_TIMEOUT_ATTEMPTS = 2

        const val TIMEOUT_MILLIS = 15_000
        const val MAX_SINGLE_DELAY_MILLIS = 5_000L

        /** How far apart the workers spread themselves when a shared pause ends. */
        const val JITTER_MILLIS = 1_000L
        const val HTTP_TOO_MANY_REQUESTS = 429
    }
}

/**
 * What the server is asked to draw an icon for: the site's domain, or failing that the entry's label.
 *
 * The label goes into the address of the request, so it is encoded, and it is not sent at all for an entry that is
 * encrypted end to end: the server is not meant to learn that label, and an address ends up in its logs. Such an
 * entry gets the server's default icon, which is what the official client asks for as well.
 */
internal fun faviconSubject(host: String?, password: Password): String =
    when {
        host != null -> host
        password.cseType != "none" || password.label.isBlank() -> "default"
        else -> URLEncoder.encode(password.label, Charsets.UTF_8.name()).replace("+", "%20")
    }
