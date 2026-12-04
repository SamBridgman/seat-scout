package edu.bu.seatscout

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.content.Context
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

internal data class NearbyLocation(
    val position: CampusCoordinate? = null,
    val approximate: Boolean = false,
    val locating: Boolean = false,
    val error: String? = null
)

internal fun Context.hasLocationPermission(): Boolean =
    ContextCompat.checkSelfPermission(this, ACCESS_COARSE_LOCATION) == PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(this, ACCESS_FINE_LOCATION) == PERMISSION_GRANTED

internal suspend fun findNearbyLocation(context: Context): NearbyLocation {
    if (!context.hasLocationPermission()) return NearbyLocation(error = "Location permission is off.")
    val precise = ContextCompat.checkSelfPermission(context, ACCESS_FINE_LOCATION) == PERMISSION_GRANTED
    val manager = context.getSystemService(LocationManager::class.java)
        ?: return NearbyLocation(error = "Location is unavailable on this device.")
    val providers = listOfNotNull(
        if (Build.VERSION.SDK_INT >= 31) LocationManager.FUSED_PROVIDER else null,
        LocationManager.NETWORK_PROVIDER,
        LocationManager.GPS_PROVIDER.takeIf { precise }
    ).filter(manager::isProviderEnabled)
    if (providers.isEmpty()) return NearbyLocation(error = "Turn on device location and try again.")

    val requests = providers.associateWith { CancellationSignal() }
    return try {
        val location = withTimeoutOrNull(15_000) {
            suspendCancellableCoroutine<Location?> { continuation ->
                val executor = ContextCompat.getMainExecutor(context)
                var pending = requests.size
                for ((provider, signal) in requests) {
                    LocationManagerCompat.getCurrentLocation(manager, provider, signal, executor) { fix ->
                        pending--
                        if (continuation.isActive && (fix != null || pending == 0)) continuation.resume(fix)
                    }
                }
            }
        }
        location?.let {
            NearbyLocation(
                CampusCoordinate(it.latitude, it.longitude),
                approximate = !precise || (it.hasAccuracy() && it.accuracy >= 250f)
            )
        } ?: NearbyLocation(error = "Couldn't get your location. Try again.")
    } catch (_: SecurityException) {
        NearbyLocation(error = "Location permission is off.")
    } catch (_: IllegalArgumentException) {
        NearbyLocation(error = "Location is unavailable. Try again.")
    } finally {
        requests.values.forEach(CancellationSignal::cancel)
    }
}
