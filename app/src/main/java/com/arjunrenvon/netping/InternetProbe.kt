package com.arjunrenvon.netping

import android.net.Network
import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs

internal data class InternetReading(
    val download: Double? = null,
    val upload: Double? = null,
    val ping: Double? = null,
    val jitter: Double? = null,
    val packetLoss: Double? = null,
    val status: String = "Starts with your test"
)

internal class InternetProbe {
    suspend fun measure(route: Network, publish: (InternetReading) -> Unit) {
        var reading = InternetReading(status = "Measuring HTTPS latency")
        publish(reading)
        // Warm the route before timing HTTPS probes.
        if (download(route, 0) == null) {
            publish(reading.copy(status = "Cloudflare test endpoint unavailable"))
            return
        }
        val delays = List(6) {
            val sample = download(route, 0)?.millis
            delay(120)
            sample
        }
        val valid = delays.filterNotNull()
        val differences = delays.zipWithNext().mapNotNull { (a, b) ->
            if (a != null && b != null) abs(a - b) else null
        }
        reading = reading.copy(
            ping = valid.takeIf { it.isNotEmpty() }?.average(),
            jitter = differences.takeIf { it.isNotEmpty() }?.average(),
            status = "Measuring download"
        )
        publish(reading)

        val down = download(route, 4_000_000)?.mbps
        reading = reading.copy(download = down, status = "Measuring upload")
        publish(reading)
        val up = upload(route, 1_000_000)?.mbps
        reading = reading.copy(
            upload = up,
            status = when {
                down != null && up != null -> "Measurements update during the test"
                down != null || up != null || valid.isNotEmpty() -> "Some measurements unavailable"
                else -> "Cloudflare test endpoint unavailable"
            }
        )
        publish(reading)
    }

    private data class Transfer(val bytes: Int, val millis: Double) {
        val mbps: Double get() = bytes * 8.0 / (millis * 1_000.0)
    }

    private suspend fun download(network: Network, bytes: Int): Transfer? =
        request(network, "/__down?bytes=$bytes") { connection ->
            val start = SystemClock.elapsedRealtimeNanos()
            requireSuccess(connection)
            if (bytes == 0) {
                val elapsed = duration(start)
                connection.inputStream.close()
                Transfer(0, elapsed)
            } else {
                val count = connection.inputStream.use { input ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0
                    while (total < bytes) {
                        val read = input.read(buffer, 0, minOf(buffer.size, bytes - total))
                        if (read == -1) break
                        total += read
                    }
                    total
                }
                Transfer(count, duration(start)).takeIf { count == bytes }
            }
        }

    private suspend fun upload(network: Network, bytes: Int): Transfer? =
        request(network, "/__up") { connection ->
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/octet-stream")
            connection.setFixedLengthStreamingMode(bytes)
            val start = SystemClock.elapsedRealtimeNanos()
            connection.outputStream.use { output ->
                val data = ByteArray(64 * 1024)
                var sent = 0
                while (sent < bytes) {
                    val count = minOf(data.size, bytes - sent)
                    output.write(data, 0, count)
                    sent += count
                }
            }
            requireSuccess(connection)
            Transfer(bytes, duration(start))
        }

    private fun requireSuccess(connection: HttpURLConnection) {
        if (connection.responseCode !in 200..299) throw IOException("Unexpected HTTP status")
    }

    private fun duration(start: Long) =
        (SystemClock.elapsedRealtimeNanos() - start).coerceAtLeast(1L) / 1_000_000.0

    private suspend fun request(
        network: Network,
        path: String,
        execute: (HttpURLConnection) -> Transfer?
    ): Transfer? = withTimeoutOrNull(10_000L) {
        suspendCancellableCoroutine { continuation ->
            val connection = AtomicReference<HttpURLConnection?>()
            continuation.invokeOnCancellation {
                Dispatchers.IO.dispatch(EmptyCoroutineContext) { connection.getAndSet(null)?.disconnect() }
            }
            Dispatchers.IO.dispatch(EmptyCoroutineContext) {
                if (!continuation.isActive) return@dispatch
                try {
                    val opened = network.openConnection(URL("https://speed.cloudflare.com$path")) as HttpURLConnection
                    connection.set(opened)
                    if (!continuation.isActive) return@dispatch
                    opened.connectTimeout = 5_000
                    opened.readTimeout = 5_000
                    opened.instanceFollowRedirects = false
                    opened.useCaches = false
                    opened.setRequestProperty("Cache-Control", "no-cache")
                    opened.setRequestProperty("Accept-Encoding", "identity")
                    continuation.resume(execute(opened))
                } catch (_: IOException) {
                    continuation.resume(null)
                } catch (_: SecurityException) {
                    continuation.resume(null)
                } catch (failure: Exception) {
                    continuation.resumeWithException(failure)
                } finally {
                    connection.getAndSet(null)?.disconnect()
                }
            }
        }
    }
}
