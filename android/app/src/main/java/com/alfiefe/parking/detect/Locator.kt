package com.alfiefe.parking.detect

import android.Manifest.permission.ACCESS_BACKGROUND_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.location.LocationRequest
import android.os.Build
import android.os.SystemClock
import com.alfiefe.parking.model.Place
import com.alfiefe.parking.rules.Capture
import com.alfiefe.parking.rules.distanceM
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** Ubicación con lo que trae Android, sin las librerías de Google. */
class Locator(private val context: Context) {
    private val manager = context.getSystemService(LocationManager::class.java)

    val allowed get() = context.checkSelfPermission(ACCESS_FINE_LOCATION) == PERMISSION_GRANTED
    val allowedAlways get() = allowed && context.checkSelfPermission(ACCESS_BACKGROUND_LOCATION) == PERMISSION_GRANTED
    val isOn get() = manager.isLocationEnabled

    private val providers
        get() = listOf(LocationManager.FUSED_PROVIDER, LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .filter(manager::isProviderEnabled)

    /** Las últimas posiciones conocidas: en un garaje suele ser la de la entrada. */
    @SuppressLint("MissingPermission")
    fun lastKnown(): List<Place> = if (!allowed) {
        emptyList()
    } else {
        providers.mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull()?.toPlace() }
            .filter { System.currentTimeMillis() - it.at < MAX_AGE_MS }
    }

    /**
     * Mide hasta tener una posición buena o agotar el tiempo. Escucha un mínimo
     * aunque la primera ya valga: hace falta para ver si el móvil sigue en marcha.
     */
    suspend fun measure(leftCarAt: Long, known: List<Place> = emptyList(), onFix: (String, Place) -> Unit = { _, _ -> }): Capture {
        val fixes = known.toMutableList()
        val start = SystemClock.elapsedRealtime()
        if (allowed) {
            withTimeoutOrNull(Capture.MAX_MS) {
                updates().takeWhile { (provider, place) ->
                    fixes += place
                    onFix(provider, place)
                    val listened = SystemClock.elapsedRealtime() - start
                    listened < MIN_LISTEN_MS || !Capture(leftCarAt, fixes).isGoodEnough
                }.collect { }
            }
        }
        return Capture(leftCarAt, fixes)
    }

    @SuppressLint("MissingPermission")
    private fun updates(): Flow<Pair<String, Place>> = callbackFlow {
        val request = LocationRequest.Builder(1_000).setQuality(LocationRequest.QUALITY_HIGH_ACCURACY).build()
        val listeners = providers.map { provider ->
            LocationListener { location: Location -> trySend(provider to location.toPlace()) }
                .also { manager.requestLocationUpdates(provider, request, context.mainExecutor, it) }
        }
        awaitClose { listeners.forEach(manager::removeUpdates) }
    }

    /** La calle, o null si no hay red. Lo resuelve el servicio de direcciones del sistema. */
    suspend fun address(place: Place): String? {
        if (!Geocoder.isPresent()) return null
        return withTimeoutOrNull(10_000) {
            if (Build.VERSION.SDK_INT >= 33) {
                suspendCancellableCoroutine { continuation ->
                    Geocoder(context).getFromLocation(place.lat, place.lon, RESULTS, object : Geocoder.GeocodeListener {
                        override fun onGeocode(addresses: MutableList<Address>) {
                            if (continuation.isActive) continuation.resume(addresses.streetNear(place))
                        }

                        override fun onError(message: String?) {
                            if (continuation.isActive) continuation.resume(null)
                        }
                    })
                }
            } else {
                @Suppress("DEPRECATION")
                runCatching { Geocoder(context).getFromLocation(place.lat, place.lon, RESULTS)?.streetNear(place) }.getOrNull()
            }
        }
    }

    /** El servicio a veces responde con un lugar a kilómetros: mejor sin calle que con otra. */
    private fun List<Address>.streetNear(place: Place): String? =
        filter { it.thoroughfare != null && it.hasLatitude() && it.hasLongitude() }
            .map { it to distanceM(it.latitude, it.longitude, place.lat, place.lon) }
            .filter { (_, distance) -> distance <= MAX_STREET_M }
            .minByOrNull { (_, distance) -> distance }
            ?.let { (address, _) -> listOfNotNull(address.thoroughfare, address.subThoroughfare).joinToString(" ") }

    private fun Location.toPlace() = Place(
        lat = latitude,
        lon = longitude,
        accuracyM = if (hasAccuracy()) accuracy.toDouble() else null,
        at = System.currentTimeMillis() - (SystemClock.elapsedRealtimeNanos() - elapsedRealtimeNanos) / 1_000_000,
        speedMps = if (hasSpeed()) speed.toDouble() else null,
    )

    private companion object {
        const val MIN_LISTEN_MS = 8_000L
        const val RESULTS = 5
        const val MAX_STREET_M = 150.0
        const val MAX_AGE_MS = 10 * 60_000L
    }
}
