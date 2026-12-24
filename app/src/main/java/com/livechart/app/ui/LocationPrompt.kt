package com.livechart.app.ui

import com.livechart.app.data.rethrowIfCancelled
import com.livechart.app.data.safely
import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.google.android.gms.common.api.ResolvableApiException
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.LocationSettingsRequest
import com.google.android.gms.location.Priority

private fun Context.findActivity(): Activity? {
    var c = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

/**
 * Asks for location permission, then shows Google's "Turn on location" dialog
 * (the same one Google Maps uses) if GPS is off. Calls `onReady(true)` when
 * location can be used, `onReady(false)` if the user declined.
 */
class LocationEnabler internal constructor(private val start: (onReady: (Boolean) -> Unit) -> Unit) {
    fun request(onReady: (Boolean) -> Unit) = start(onReady)
}

@Composable
fun rememberLocationEnabler(): LocationEnabler {
    val ctx = LocalContext.current
    val pending = remember { arrayOfNulls<(Boolean) -> Unit>(1) }

    val settingsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        pending[0]?.invoke(res.resultCode == Activity.RESULT_OK)
        pending[0] = null
    }

    fun checkSettings() {
        val req = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 2000L).build()
        val settings = LocationSettingsRequest.Builder().addLocationRequest(req).setAlwaysShow(true).build()
        LocationServices.getSettingsClient(ctx).checkLocationSettings(settings)
            .addOnSuccessListener { pending[0]?.invoke(true); pending[0] = null }
            .addOnFailureListener { e ->
                if (e is ResolvableApiException && ctx.findActivity() != null) {
                    safely { settingsLauncher.launch(IntentSenderRequest.Builder(e.resolution).build()) }
                        .onFailure { pending[0]?.invoke(false); pending[0] = null }
                } else {
                    pending[0]?.invoke(false); pending[0] = null
                }
            }
    }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        if (granted.values.any { it }) checkSettings() else { pending[0]?.invoke(false); pending[0] = null }
    }

    return remember {
        LocationEnabler { onReady ->
            pending[0] = onReady
            if (hasLocationPermission(ctx)) checkSettings()
            else permLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        }
    }
}
