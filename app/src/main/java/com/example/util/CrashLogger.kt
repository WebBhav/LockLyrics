package com.example.util

import android.content.Context
import android.os.Build
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

object CrashLogger {

    private const val CRASH_FILE_NAME = "last_crash_trace.txt"
    private val installed = AtomicBoolean(false)

    fun install(context: Context) {
        if (!installed.compareAndSet(false, true)) return
        val appContext = context.applicationContext
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()

        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                writeCrashTrace(appContext, thread, throwable)
            } catch (_: Throwable) {
                // Never throw from the uncaught exception handler
            } finally {
                previousHandler?.uncaughtException(thread, throwable)
            }
        }
    }

    fun readLastCrash(context: Context): String? {
        return try {
            val file = crashFile(context)
            if (!file.exists()) return null
            file.readText(Charsets.UTF_8).takeIf { it.isNotBlank() }
        } catch (_: Throwable) {
            null
        }
    }

    fun clearLastCrash(context: Context) {
        try {
            val file = crashFile(context)
            if (file.exists()) {
                file.delete()
            }
        } catch (_: Throwable) {
            // Ignore cleanup errors
        }
    }

    private fun writeCrashTrace(context: Context, thread: Thread, throwable: Throwable) {
        val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS Z", Locale.US).format(Date())
        val stackWriter = StringWriter()
        throwable.printStackTrace(PrintWriter(stackWriter))

        val report = buildString {
            appendLine("Time: $timestamp")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT})")
            appendLine("Thread: ${thread.name}")
            appendLine()
            append(stackWriter.toString())
        }

        val file = crashFile(context)
        file.parentFile?.mkdirs()
        file.writeText(report, Charsets.UTF_8)
    }

    private fun crashFile(context: Context): File {
        return File(context.applicationContext.filesDir, CRASH_FILE_NAME)
    }
}
