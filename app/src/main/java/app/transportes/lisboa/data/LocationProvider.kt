package app.transportes.lisboa.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/** Localização sem Google Play Services, para a app funcionar em qualquer Android. */
class LocationProvider(private val context: Context) {
    private val manager = context.getSystemService(LocationManager::class.java)

    fun hasPermission(): Boolean = PERMISSIONS.any {
        context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
    }

    @SuppressLint("MissingPermission")
    suspend fun current(): LatLon? {
        if (!hasPermission()) return null
        val fineGranted = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        val providers = manager.getProviders(true).filter { fineGranted || it != LocationManager.GPS_PROVIDER }
        val recent = providers.mapNotNull { manager.getLastKnownLocation(it) }.maxByOrNull { it.time }
        if (recent != null && System.currentTimeMillis() - recent.time < 60_000) return recent.toLatLon()

        val fresh = withTimeoutOrNull(12_000) { firstUpdate(providers) }
        return (fresh ?: recent)?.toLatLon()
    }

    @SuppressLint("MissingPermission")
    private suspend fun firstUpdate(providers: List<String>): Location? =
        suspendCancellableCoroutine { continuation ->
            val active = providers.filter { it != LocationManager.PASSIVE_PROVIDER }
            if (active.isEmpty()) {
                continuation.resume(null)
                return@suspendCancellableCoroutine
            }
            val listener = object : LocationListener {
                override fun onLocationChanged(location: Location) {
                    manager.removeUpdates(this)
                    if (continuation.isActive) continuation.resume(location)
                }

                // Sem implementação por omissão antes do Android 11.
                override fun onProviderEnabled(provider: String) = Unit
                override fun onProviderDisabled(provider: String) = Unit

                @Deprecated("Só chamado em versões antigas do Android")
                override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
            }
            continuation.invokeOnCancellation { manager.removeUpdates(listener) }
            active.forEach { manager.requestLocationUpdates(it, 0L, 0f, listener, Looper.getMainLooper()) }
        }

    private fun Location.toLatLon() = LatLon(latitude, longitude)

    companion object {
        val PERMISSIONS = arrayOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        )
    }
}
