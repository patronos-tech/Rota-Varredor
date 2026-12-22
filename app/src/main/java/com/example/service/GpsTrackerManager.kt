package com.example.service

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.example.model.PontoGps
import com.example.model.Ponto
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sqrt

/**
 * GPS do celular, com filtro para a bolinha não ficar pulando:
 * - usa o GPS (e o "fused" do Android 12+, que junta GPS, Wi-Fi e sensores);
 * - ignora a posição pela rede (antena/Wi-Fi, que erra 30 a 1000 m) quando o GPS está respondendo;
 * - suaviza as leituras pesando pela precisão de cada uma (filtro de Kalman para quem anda a pé).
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

    // Filtro
    private var lat = 0.0
    private var lon = 0.0
    private var variancia = -1.0          // m², < 0 = sem leitura ainda
    private var tempoFiltro = 0L          // ms (relógio do aparelho)
    private var ultimoGps = 0L            // ms da última leitura boa de GPS/fused
    private val ruidoAndando = 1.6        // m/s: quanto a pessoa pode mudar de lugar entre leituras

    fun temPermissao(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun setModoSimulador(simulador: Boolean) {
        _modoSimulador.value = simulador
        variancia = -1.0
        if (!simulador) iniciarGpsReal()
    }

    fun setPosicaoManual(p: Ponto) {
        _posicaoAtual.value = PontoGps(lat = p.lat, lon = p.lon, precisaoMetros = 5f)
    }

    private fun distMetros(aLat: Double, aLon: Double, bLat: Double, bLon: Double): Double {
        val k = cos(Math.toRadians(aLat)) * 111320.0
        val dx = (bLon - aLon) * k
        val dy = (bLat - aLat) * 110540.0
        return sqrt(dx * dx + dy * dy)
    }

    private fun receber(location: Location, inicial: Boolean = false) {
        if (_modoSimulador.value) return
        val agora = SystemClock.elapsedRealtime()
        val tempo = location.elapsedRealtimeNanos / 1_000_000
        if (!inicial && agora - tempo > 30_000) return            // leitura velha
        val prec = max(location.accuracy.toDouble(), 3.0)
        val daRede = location.provider == LocationManager.NETWORK_PROVIDER
        if (daRede) {
            // Rede só serve enquanto o GPS ainda não respondeu
            if (agora - ultimoGps < 20_000) return
        } else if (prec <= 30) {
            ultimoGps = agora
        }
        // Leitura muito ruim quando já temos uma boa: ignora
        if (variancia >= 0 && prec > 60 && sqrt(variancia) < 25 && agora - tempoFiltro < 30_000) return

        if (variancia < 0 || agora - tempoFiltro > 60_000) {
            lat = location.latitude; lon = location.longitude; variancia = prec * prec; tempoFiltro = tempo
        } else {
            val dt = max(0L, tempo - tempoFiltro) / 1000.0
            variancia += dt * ruidoAndando * ruidoAndando
            tempoFiltro = max(tempoFiltro, tempo)
            // Salto grande com leitura boa (ex.: saiu de dentro de um lugar coberto): confia na nova
            if (prec < 20 && distMetros(lat, lon, location.latitude, location.longitude) > 4 * sqrt(variancia) + 40) {
                lat = location.latitude; lon = location.longitude; variancia = prec * prec
            } else {
                val k = variancia / (variancia + prec * prec)
                lat += k * (location.latitude - lat)
                lon += k * (location.longitude - lon)
                variancia *= (1 - k)
            }
        }
        _posicaoAtual.value = PontoGps(
            lat = lat,
            lon = lon,
            precisaoMetros = location.accuracy,
            rumo = if (location.hasBearing() && location.hasSpeed() && location.speed > 0.8f) location.bearing else null,
            velocidade = if (location.hasSpeed()) location.speed else null,
            latBruta = location.latitude,
            lonBruta = location.longitude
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
            val provedores = lm.allProviders
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, l, Looper.getMainLooper())
            }
            if (Build.VERSION.SDK_INT >= 31 && provedores.contains("fused")) {
                runCatching { lm.requestLocationUpdates("fused", 1000L, 0f, l, Looper.getMainLooper()) }
            }
            // Rede dá uma posição aproximada rápido enquanto o GPS "pega"
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 5000L, 5f, l, Looper.getMainLooper())
            }
            val ultima = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
                .mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
                .maxByOrNull { it.elapsedRealtimeNanos }
            if (ultima != null && _posicaoAtual.value == null) receber(ultima, inicial = true)
            _gpsLigado.value = true
        } catch (e: SecurityException) {
            listener = null
            _gpsLigado.value = false
        } catch (e: IllegalArgumentException) {
            _gpsLigado.value = listener != null
        }
    }
}
