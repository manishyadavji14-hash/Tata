package com.livechart.app.ui

import com.livechart.app.data.rethrowIfCancelled
import com.livechart.app.data.safely
import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat

/** Live GPS speed readings. Everything stays on the phone. */
class GpsSpeedState {
    var speed by mutableFloatStateOf(0f)
    var max by mutableFloatStateOf(0f)
    var distanceM by mutableFloatStateOf(0f)
    var accuracy by mutableFloatStateOf(0f)
    var startedAt by mutableLongStateOf(0L)
    var lat by mutableStateOf<Double?>(null)
    var lon by mutableStateOf<Double?>(null)
    var fixAt by mutableLongStateOf(0L)
    internal var last: Location? = null

    fun reset() {
        max = 0f; distanceM = 0f; startedAt = 0L; last = null
    }

    val avgKmh: Float
        get() {
            val h = if (startedAt > 0) (System.currentTimeMillis() - startedAt) / 3_600_000f else 0f
            return if (h > 0.01f) distanceM / 1000f / h else 0f
        }
}

fun hasLocationPermission(ctx: Context) =
    ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

@SuppressLint("MissingPermission")
@Composable
fun rememberGpsSpeed(active: Boolean): GpsSpeedState {
    val ctx = LocalContext.current
    val state = remember { GpsSpeedState() }
    DisposableEffect(active) {
        if (!active || !hasLocationPermission(ctx)) return@DisposableEffect onDispose { }
        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val listener = LocationListener { loc ->
            val prev = state.last
            val kmh = if (loc.hasSpeed()) loc.speed * 3.6f else prev?.let { p ->
                val dt = (loc.time - p.time) / 1000f
                if (dt > 0) p.distanceTo(loc) / dt * 3.6f else 0f
            } ?: 0f
            state.speed = kmh
            if (kmh > state.max) state.max = kmh
            if (prev != null && loc.accuracy < 50) state.distanceM += prev.distanceTo(loc)
            state.accuracy = loc.accuracy
            state.last = loc
            state.lat = loc.latitude
            state.lon = loc.longitude
            state.fixAt = System.currentTimeMillis()
            if (state.startedAt == 0L) state.startedAt = System.currentTimeMillis()
        }
        safely { lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, listener) }
        onDispose { lm.removeUpdates(listener) }
    }
    return state
}
