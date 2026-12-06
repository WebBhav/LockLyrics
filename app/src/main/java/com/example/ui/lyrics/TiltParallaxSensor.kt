package com.example.ui.lyrics

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.PowerManager
import android.view.Surface
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.math.exp

private const val TILT_LOW_PASS_ALPHA = 0.16f
private const val TILT_BASELINE_TAU_SEC = 3.0f // 3-second high-pass re-centering baseline
private const val ROTATION_MAX_RAD = 0.42f // ~24 degrees full tilt
private const val ACCEL_GRAVITY = 9.81f
private const val ACCEL_MAX_TILT = 0.42f

/**
 * Returns true if the device provides either [Sensor.TYPE_GAME_ROTATION_VECTOR] or
 * [Sensor.TYPE_ACCELEROMETER] for tilt parallax. Never throws.
 */
fun hasTiltParallaxSensor(context: Context): Boolean {
    return runCatching {
        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            ?: return false
        sensorManager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) != null ||
            sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null
    }.getOrDefault(false)
}

/**
 * Observes phone tilt via [Sensor.TYPE_GAME_ROTATION_VECTOR] (falling back to
 * [Sensor.TYPE_ACCELEROMETER]) and outputs a low-pass filtered normalized tilt vector
 * in `[-1f, 1f]` relative to a slowly re-centering baseline (high-pass time constant ~3 s)
 * so the view returns smoothly to center whenever the phone lies still.
 *
 * Registers the sensor ONLY while [enabled] is true, the activity lifecycle is RESUMED,
 * and the screen is interactive/on. Immediately unregisters on ON_PAUSE, screen off,
 * or dispose. Never throws on the UI thread.
 */
@Composable
fun rememberTiltParallax(enabled: Boolean): State<Offset> {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val tiltState = remember { mutableStateOf(Offset.Zero) }

    var isResumed by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    var isScreenOn by remember(context) {
        mutableStateOf(
            runCatching {
                val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
                pm?.isInteractive ?: true
            }.getOrDefault(true)
        )
    }

    // Track activity resume/pause strictly so sensor unregisters in onPause
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    isResumed = true
                    isScreenOn = runCatching {
                        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
                        pm?.isInteractive ?: true
                    }.getOrDefault(true)
                }
                Lifecycle.Event.ON_PAUSE -> {
                    isResumed = false
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Track screen on/off broadcasts so sensor never runs while the display is off
    DisposableEffect(context, enabled) {
        if (!enabled) {
            return@DisposableEffect onDispose {}
        }
        val screenReceiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                when (intent?.action) {
                    Intent.ACTION_SCREEN_ON -> isScreenOn = true
                    Intent.ACTION_SCREEN_OFF -> isScreenOn = false
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        val receiverRegistered = runCatching {
            ContextCompat.registerReceiver(
                context,
                screenReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            true
        }.getOrDefault(false)

        onDispose {
            if (receiverRegistered) {
                runCatching { context.unregisterReceiver(screenReceiver) }
            }
        }
    }

    val shouldListen = enabled && isResumed && isScreenOn

    DisposableEffect(context, shouldListen) {
        if (!shouldListen) {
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
        var lastTimestampNs = 0L
        var baseX = 0f
        var baseY = 0f
        var filteredX = 0f
        var filteredY = 0f

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent?) {
                if (event == null || event.values == null) return
                runCatching {
                    val rotation = currentDisplayRotation(context)
                    val dtSec = if (lastTimestampNs > 0L && event.timestamp > lastTimestampNs) {
                        ((event.timestamp - lastTimestampNs) * 1e-9f).coerceIn(0.001f, 0.25f)
                    } else {
                        0.02f
                    }
                    lastTimestampNs = event.timestamp
                    val baselineAlpha = 1f - exp(-dtSec / TILT_BASELINE_TAU_SEC)

                    val measuredX: Float
                    val measuredY: Float
                    val maxRange: Float

                    if (event.sensor.type == Sensor.TYPE_GAME_ROTATION_VECTOR) {
                        SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                        remapForDisplayRotation(rotationMatrix, remappedMatrix, rotation)
                        SensorManager.getOrientation(remappedMatrix, orientation)
                        // orientation[1] = pitch (rad), orientation[2] = roll (rad)
                        measuredX = orientation[2]
                        measuredY = orientation[1]
                        maxRange = ROTATION_MAX_RAD
                    } else {
                        val ax = event.values.getOrElse(0) { 0f } / ACCEL_GRAVITY
                        val ay = event.values.getOrElse(1) { 0f } / ACCEL_GRAVITY
                        when (rotation) {
                            Surface.ROTATION_90 -> {
                                measuredX = ay
                                measuredY = -ax
                            }
                            Surface.ROTATION_180 -> {
                                measuredX = -ax
                                measuredY = -ay
                            }
                            Surface.ROTATION_270 -> {
                                measuredX = -ay
                                measuredY = ax
                            }
                            else -> {
                                measuredX = -ax
                                measuredY = ay
                            }
                        }
                        maxRange = ACCEL_MAX_TILT
                    }

                    if (!hasBaseline) {
                        baseX = measuredX
                        baseY = measuredY
                        hasBaseline = true
                    } else {
                        // High-pass re-centering baseline (tau ~= 3 s)
                        baseX += baselineAlpha * (measuredX - baseX)
                        baseY += baselineAlpha * (measuredY - baseY)
                    }

                    val targetX = ((measuredX - baseX) / maxRange).coerceIn(-1f, 1f)
                    val targetY = ((measuredY - baseY) / maxRange).coerceIn(-1f, 1f)

                    filteredX += TILT_LOW_PASS_ALPHA * (targetX - filteredX)
                    filteredY += TILT_LOW_PASS_ALPHA * (targetY - filteredY)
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
