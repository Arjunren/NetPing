package com.arjunrenvon.netping

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import android.os.Bundle
import android.os.SystemClock

internal data class Coordinates(val latitude: Double, val longitude: Double)

internal data class Journey(
    val start: Coordinates? = null,
    val current: Coordinates? = null,
    val meters: Double? = null,
    val accuracy: Float? = null,
    val status: String = "GPS starts with your test"
)

internal class LocationTracker(
    private val context: Context,
    private val publish: (Journey) -> Unit
) : LocationListener {
    private val manager = context.getSystemService(LocationManager::class.java)
    private var anchor: Location? = null
    private var latest: Location? = null
    private var journey = Journey()
    private var startedAt = 0L
    private var lastFixAt = 0L
    private var registered = false

    @SuppressLint("MissingPermission")
    fun start() {
        startedAt = SystemClock.elapsedRealtimeNanos()
        when {
            !context.hasPermission(Manifest.permission.ACCESS_FINE_LOCATION) ->
                update("Precise location permission is required for GPS distance")
            LocationManager.GPS_PROVIDER !in manager.allProviders -> update("GPS unavailable on this device")
            else -> {
                try {
                    manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 2_000L, 0f, this, Looper.getMainLooper())
                    registered = true
                    update(if (manager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                        "Waiting for a GPS fix"
                    } else "GPS is off · enable Location in Android settings")
                } catch (_: SecurityException) {
                    update("Precise location permission is required for GPS distance")
                } catch (_: IllegalArgumentException) {
                    update("GPS unavailable on this device")
                }
            }
        }
    }

    override fun onLocationChanged(location: Location) {
        if (!registered || location.elapsedRealtimeNanos < startedAt ||
            location.elapsedRealtimeNanos <= lastFixAt) return
        lastFixAt = location.elapsedRealtimeNanos
        if (!location.hasAccuracy() || location.accuracy > 35f) {
            anchor = null
            update("Waiting for a more accurate GPS fix")
            return
        }

        val previousFix = latest
        val gapNanos = previousFix?.let { location.elapsedRealtimeNanos - it.elapsedRealtimeNanos }
        // A gap or a jump faster than ordinary air travel cannot establish a continuous route.
        val jumped = previousFix != null && gapNanos != null &&
            previousFix.distanceTo(location) > 100.0 + 350.0 * (gapNanos / 1_000_000_000.0)
        if (jumped || gapNanos != null && gapNanos > 20_000_000_000L) anchor = null
        val coordinates = Coordinates(location.latitude, location.longitude)
        val previous = anchor
        val leg = previous?.distanceTo(location)?.toDouble() ?: 0.0
        // Require movement beyond the reported accuracy of both fixes to suppress stationary drift.
        val moved = previous != null && leg >= maxOf(5f, previous.accuracy, location.accuracy)
        if (previous == null || moved) anchor = location
        latest = location
        journey = Journey(
            start = journey.start ?: coordinates,
            current = coordinates,
            meters = (journey.meters ?: 0.0) + if (moved) leg else 0.0,
            accuracy = location.accuracy,
            status = if (jumped) "GPS position jumped · distance unchanged" else "GPS tracking"
        )
        publish(journey)
    }

    override fun onProviderEnabled(provider: String) = update("Waiting for a GPS fix")

    @Deprecated("Kept for the LocationListener interface on Android 8 and 9")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit

    override fun onProviderDisabled(provider: String) {
        anchor = null
        update("GPS is off · enable Location in Android settings")
    }

    fun checkFix() {
        val last = latest
        val now = SystemClock.elapsedRealtimeNanos()
        if (last == null && journey.status == "Waiting for a GPS fix" &&
            now - startedAt > 20_000_000_000L) {
            update("GPS fix unavailable · still searching")
        }
        if ((journey.status == "GPS tracking" || journey.status.startsWith("GPS position jumped")) &&
            last != null && now - last.elapsedRealtimeNanos > 20_000_000_000L) {
            anchor = null
            update("GPS fix lost · waiting for an update")
        }
    }

    fun stop() {
        if (registered) manager.removeUpdates(this)
        registered = false
    }

    private fun update(status: String) {
        journey = journey.copy(status = status)
        publish(journey)
    }
}
