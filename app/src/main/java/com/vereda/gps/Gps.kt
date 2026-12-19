package com.vereda.gps

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Lectura de posición. [time] es el instante (reloj del teléfono) en que llegó. */
data class Fix(
    val lat: Double, val lon: Double, val alt: Double?, val acc: Float,
    val speed: Float?, val bearing: Float?, val time: Long
)

/** GPS del teléfono sin depender de Google Play Services (funciona también en Huawei). */
object Gps {
    private val _fix = MutableStateFlow<Fix?>(null)
    val fix: StateFlow<Fix?> = _fix.asStateFlow()
    private val _gpsOn = MutableStateFlow(true)
    val gpsOn: StateFlow<Boolean> = _gpsOn.asStateFlow()
    private val _hasPerm = MutableStateFlow(false)
    val hasPermission: StateFlow<Boolean> = _hasPerm.asStateFlow()

    private val owners = HashSet<String>()
    private var registered = false
    private var lastGpsAt = 0L

    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) = handle(location)
        @Deprecated("Obsoleto en la API 29")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        override fun onProviderEnabled(provider: String) { restart() }
        override fun onProviderDisabled(provider: String) { restart() }
    }

    private fun handle(l: Location) {
        val now = System.currentTimeMillis()
        if (l.provider == LocationManager.GPS_PROVIDER) lastGpsAt = now
        else if (now - lastGpsAt < 15_000) return            // con GPS reciente se ignora la red
        _fix.value = Fix(
            l.latitude, l.longitude,
            if (l.hasAltitude()) l.altitude else null,
            if (l.hasAccuracy()) l.accuracy else 100f,
            if (l.hasSpeed()) l.speed else null,
            if (l.hasBearing()) l.bearing else null,
            now
        )
    }

    @Synchronized fun acquire(who: String) {
        owners.add(who)
        if (!registered) register()
    }

    @Synchronized fun release(who: String) {
        owners.remove(who)
        if (owners.isEmpty()) unregister()
    }

    /** Llamar tras conceder el permiso de ubicación. */
    @Synchronized fun refresh() {
        if (owners.isNotEmpty()) restart() else updatePermission()
    }

    private fun updatePermission() {
        val ctx = VeredaApp.instance
        _hasPerm.value = ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val lm = ctx.getSystemService(LocationManager::class.java)
        _gpsOn.value = lm?.isProviderEnabled(LocationManager.GPS_PROVIDER) ?: false
    }

    @Synchronized private fun restart() {
        unregister()
        if (owners.isNotEmpty()) register()
    }

    @SuppressLint("MissingPermission")
    private fun register() {
        updatePermission()
        if (!_hasPerm.value) return
        val ctx = VeredaApp.instance
        val lm = ctx.getSystemService(LocationManager::class.java) ?: return
        try {
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER))
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, listener, Looper.getMainLooper())
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER))
                lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 2000L, 0f, listener, Looper.getMainLooper())
            if (_fix.value == null) {
                val last = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                if (last != null && System.currentTimeMillis() - last.time < 120_000) handle(last)
            }
            registered = true
        } catch (_: SecurityException) {
            _hasPerm.value = false
        }
    }

    private fun unregister() {
        try {
            VeredaApp.instance.getSystemService(LocationManager::class.java)?.removeUpdates(listener)
        } catch (_: Exception) { }
        registered = false
    }
}
