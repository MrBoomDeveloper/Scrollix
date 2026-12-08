package com.mrboomdev.scrollix.data.diagnostics

import android.util.Log

/**
 * Mirrors [AppLog] to Logcat. Handled failures - a rejected send, an
 * unreadable session - are not crashes, so nothing else would put them there.
 * Only the diagnostics message is logged; message contents and credentials
 * never reach [AppLog] in the first place.
 */
fun installAndroidLogcatLogger() {
    AppLog.attachPlatformLogger { level, tag, message, throwable ->
        val logTag = "Scrollix/$tag"

        when (level) {
            LogLevel.Error -> Log.e(logTag, message, throwable)
            LogLevel.Warning -> Log.w(logTag, message, throwable)
            LogLevel.Info -> Log.i(logTag, message)
            LogLevel.Debug -> Log.d(logTag, message)
        }
    }
}
