package com.qianqian.player

import android.app.Application
import android.util.Log
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

/**
 * Captures fatal Java/Kotlin crashes and enables a conservative next-launch mode.
 * This is especially useful when a startup crash prevents the user from opening
 * the app to retrieve diagnostics.
 */
class QianqianApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val prefs = getSharedPreferences("qianqian_player", MODE_PRIVATE)
                val trace = StringWriter().also { writer ->
                    throwable.printStackTrace(PrintWriter(writer))
                }.toString()
                val logFile = File(getExternalFilesDir(null) ?: filesDir, "startup-crash.txt")
                logFile.writeText(
                    "Thread: ${thread.name}\n" +
                    "Time: ${System.currentTimeMillis()}\n" +
                    "Safe mode will be enabled on next launch.\n\n" + trace
                )
                prefs.edit()
                    .putBoolean("startup_safe_mode", true)
                    .putInt("startup_crash_count", prefs.getInt("startup_crash_count", 0) + 1)
                    .remove("custom_background_uri")
                    .apply()
            }.onFailure { Log.e("QianqianCrash", "Unable to persist crash report", it) }
            previousHandler?.uncaughtException(thread, throwable)
        }
    }
}
