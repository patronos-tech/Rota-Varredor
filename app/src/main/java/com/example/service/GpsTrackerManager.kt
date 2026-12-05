package com.example.service

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import androidx.core.content.ContextCompat
import com.example.model.PontoGps
import com.example.model.Ponto
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * GPS do celular. Por padrão usa o GPS de verdade.
 * O "modo teste" deixa mover a posição na mão, para treinar a rota sem sair de casa.
 */
class GpsTrackerManager(private val context: Context) {

    private val _posicaoAtual = MutableStateFlow<PontoGps?>(null)
    val posicaoAtual: StateFlow<PontoGps?> = _posicaoAtual.asStateFlow()

    private val _modoSimulador = MutableStateFlow(false)
    val modoSimulador: StateFlow<Boolean> = _modoSimulador.asStateFlow()

    private val _gpsLigado = MutableStateFlow(false)
    val gpsLigado: StateFlow<Boolean> = _gpsLigado.asStateFlow()

    private val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
    private var listener: LocationListener? = null

    fun temPermissao(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun setModoSimulador(simulador: Boolean) {
        _modoSimulador.value = simulador
        if (!simulador) iniciarGpsReal()
    }

    fun setPosicaoManual(p: Ponto) {
        _posicaoAtual.value = PontoGps(lat = p.lat, lon = p.lon, precisaoMetros = 5f)
    }

    private fun receber(location: Location) {
        if (_modoSimulador.value) return
        _posicaoAtual.value = PontoGps(
            lat = location.latitude,
            lon = location.longitude,
            precisaoMetros = location.accuracy
        )
    }

    @SuppressLint("MissingPermission")
    fun iniciarGpsReal() {
        if (!temPermissao() || listener != null) return
        val lm = locationManager ?: return
        try {
            val l = object : LocationListener {
                override fun onLocationChanged(location: Location) = receber(location)
                @Deprecated("Deprecated in Java")
                override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
                override fun onProviderEnabled(provider: String) {}
                override fun onProviderDisabled(provider: String) {}
            }
            listener = l
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1500L, 2f, l, Looper.getMainLooper())
            }
            // Rede dá uma posição aproximada rápido enquanto o GPS "pega"
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 5000L, 5f, l, Looper.getMainLooper())
            }
            val ultima = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
                .mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
                .maxByOrNull { it.time }
            if (ultima != null && _posicaoAtual.value == null) receber(ultima)
            _gpsLigado.value = true
        } catch (e: SecurityException) {
            listener = null
            _gpsLigado.value = false
        } catch (e: IllegalArgumentException) {
            _gpsLigado.value = listener != null
        }
    }
}
