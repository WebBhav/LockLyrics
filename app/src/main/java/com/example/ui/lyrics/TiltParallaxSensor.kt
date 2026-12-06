package com.example.ui.lyrics

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.view.Surface
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext

private const val TILT_LOW_PASS_ALPHA = 0.14f
private const val TILT_BASELINE_DRIFT_ALPHA = 0.004f
private const val ROTATION_MAX_RAD = 0.44f // ~25 degrees full tilt
private const val ACCEL_GRAVITY = 9.81f
private const val ACCEL_MAX_TILT = 0.45f

/**
 * Observes phone tilt via [Sensor.TYPE_GAME_ROTATION_VECTOR] (falling back to
 * [Sensor.TYPE_ACCELEROMETER]) and outputs a low-pass filtered normalized tilt vector
 * in `[-1f, 1f]` along screen X and Y axes.
 *
 * When [enabled] is `false`, registers no sensors and returns [Offset.Zero].
 * All sensor calls are wrapped in `runCatching` so missing hardware or OEM quirks
 * can never throw on the UI thread.
 */
@Composable
fun rememberTiltParallax(enabled: Boolean): State<Offset> {
    val context = LocalContext.current
    val tiltState = remember { mutableStateOf(Offset.Zero) }

    DisposableEffect(context, enabled) {
        if (!enabled) {
            tiltState.value = Offset.Zero
            return@DisposableEffect onDispose {}
        }

        val sensorManager = runCatching {
            context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        }.getOrNull()

        val rotationSensor = runCatching {
            sensorManager?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
        }.getOrNull()
        val accelSensor = if (rotationSensor == null) {
            runCatching {
                sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            }.getOrNull()
        } else {
            null
        }
        val activeSensor = rotationSensor ?: accelSensor

        if (sensorManager == null || activeSensor == null) {
            tiltState.value = Offset.Zero
            return@DisposableEffect onDispose {}
        }

        // Preallocated buffers so onSensorChanged performs zero heap allocations
        val rotationMatrix = FloatArray(9)
        val remappedMatrix = FloatArray(9)
        val orientation = FloatArray(3)
        var hasBaseline = false
        var baseX = 0f
        var baseY = 0f
        var filteredX = 0f
        var filteredY = 0f

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent?) {
                if (event == null || event.values == null) return
                runCatching {
                    val rotation = currentDisplayRotation(context)
                    val rawX: Float
                    val rawY: Float

                    if (event.sensor.type == Sensor.TYPE_GAME_ROTATION_VECTOR) {
                        SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                        remapForDisplayRotation(rotationMatrix, remappedMatrix, rotation)
                        SensorManager.getOrientation(remappedMatrix, orientation)
                        // orientation[1] = pitch (rad), orientation[2] = roll (rad)
                        val roll = orientation[2]
                        val pitch = orientation[1]
                        if (!hasBaseline) {
                            baseX = roll
                            baseY = pitch
                            hasBaseline = true
                        } else {
                            // Slow drift recentering so holding the phone at any natural angle stays balanced
                            baseX += TILT_BASELINE_DRIFT_ALPHA * (roll - baseX)
                            baseY += TILT_BASELINE_DRIFT_ALPHA * (pitch - baseY)
                        }
                        rawX = ((roll - baseX) / ROTATION_MAX_RAD).coerceIn(-1f, 1f)
                        rawY = ((pitch - baseY) / ROTATION_MAX_RAD).coerceIn(-1f, 1f)
                    } else {
                        val ax = event.values.getOrElse(0) { 0f } / ACCEL_GRAVITY
                        val ay = event.values.getOrElse(1) { 0f } / ACCEL_GRAVITY
                        val mappedX: Float
                        val mappedY: Float
                        when (rotation) {
                            Surface.ROTATION_90 -> {
                                mappedX = ay
                                mappedY = -ax
                            }
                            Surface.ROTATION_180 -> {
                                mappedX = -ax
                                mappedY = -ay
                            }
                            Surface.ROTATION_270 -> {
                                mappedX = -ay
                                mappedY = ax
                            }
                            else -> {
                                mappedX = -ax
                                mappedY = ay
                            }
                        }
                        if (!hasBaseline) {
                            baseX = mappedX
                            baseY = mappedY
                            hasBaseline = true
                        } else {
                            baseX += TILT_BASELINE_DRIFT_ALPHA * (mappedX - baseX)
                            baseY += TILT_BASELINE_DRIFT_ALPHA * (mappedY - baseY)
                        }
                        rawX = ((mappedX - baseX) / ACCEL_MAX_TILT).coerceIn(-1f, 1f)
                        rawY = ((mappedY - baseY) / ACCEL_MAX_TILT).coerceIn(-1f, 1f)
                    }

                    filteredX += TILT_LOW_PASS_ALPHA * (rawX - filteredX)
                    filteredY += TILT_LOW_PASS_ALPHA * (rawY - filteredY)
                    tiltState.value = Offset(filteredX, filteredY)
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }

        val registered = runCatching {
            sensorManager.registerListener(listener, activeSensor, SensorManager.SENSOR_DELAY_GAME)
        }.getOrDefault(false)

        if (!registered) {
            tiltState.value = Offset.Zero
        }

        onDispose {
            runCatching { sensorManager.unregisterListener(listener) }
            tiltState.value = Offset.Zero
        }
    }

    return tiltState
}

@Suppress("DEPRECATION")
private fun currentDisplayRotation(context: Context): Int {
    return runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            context.display.rotation
        } else {
            val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
            wm?.defaultDisplay?.rotation ?: Surface.ROTATION_0
        }
    }.getOrDefault(Surface.ROTATION_0)
}

private fun remapForDisplayRotation(
    inMatrix: FloatArray,
    outMatrix: FloatArray,
    rotation: Int,
) {
    val axisX: Int
    val axisY: Int
    when (rotation) {
        Surface.ROTATION_90 -> {
            axisX = SensorManager.AXIS_Y
            axisY = SensorManager.AXIS_MINUS_X
        }
        Surface.ROTATION_180 -> {
            axisX = SensorManager.AXIS_MINUS_X
            axisY = SensorManager.AXIS_MINUS_Y
        }
        Surface.ROTATION_270 -> {
            axisX = SensorManager.AXIS_MINUS_Y
            axisY = SensorManager.AXIS_X
        }
        else -> {
            axisX = SensorManager.AXIS_X
            axisY = SensorManager.AXIS_Y
        }
    }
    SensorManager.remapCoordinateSystem(inMatrix, axisX, axisY, outMatrix)
}
