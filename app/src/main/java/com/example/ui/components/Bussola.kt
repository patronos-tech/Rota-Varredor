package com.example.ui.components

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

/**
 * Para onde a frente do celular está virada (graus, 0 = norte, sentido horário).
 * Fica null se o celular não tem bússola. Só liga enquanto a tela que usa estiver aberta.
 */
@Composable
fun rememberBussola(ligada: Boolean = true): State<Float?> {
    val context = LocalContext.current
    val estado = remember { mutableStateOf<Float?>(null) }
    DisposableEffect(ligada) {
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val sensor = sm?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
            ?: sm?.getDefaultSensor(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR)
        if (!ligada || sm == null || sensor == null) {
            estado.value = null
            return@DisposableEffect onDispose { }
        }
        val rot = FloatArray(9)
        val ori = FloatArray(3)
        var suave: Double? = null
        var ultimo = 0L
        val ouvinte = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                SensorManager.getRotationMatrixFromVector(rot, e.values)
                SensorManager.getOrientation(rot, ori)
                val graus = (Math.toDegrees(ori[0].toDouble()) + 360.0) % 360.0
                // Suaviza sem dar a volta errada entre 359° e 0°
                val s = suave
                suave = if (s == null) graus else {
                    var d = graus - s
                    if (d > 180) d -= 360
                    if (d < -180) d += 360
                    (s + d * 0.15 + 360.0) % 360.0
                }
                val agora = System.currentTimeMillis()
                if (agora - ultimo > 120) {
                    ultimo = agora
                    estado.value = suave?.toFloat()
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        sm.registerListener(ouvinte, sensor, SensorManager.SENSOR_DELAY_UI)
        onDispose { sm.unregisterListener(ouvinte) }
    }
    return estado
}
