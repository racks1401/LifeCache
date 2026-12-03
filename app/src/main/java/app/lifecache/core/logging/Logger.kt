package app.lifecache.core.logging

import android.util.Log
import app.lifecache.BuildConfig

/**
 * Thin logging wrapper. Only logs in debug builds. Callers must pass
 * counts, source types and error class names only: never titles, text,
 * file names, coordinates or URIs (no PII in logs).
 */
object Logger {
    private const val TAG = "LifeCache"

    fun d(message: String) {
        if (BuildConfig.DEBUG) Log.d(TAG, message)
    }

    fun w(message: String, error: Throwable? = null) {
        if (BuildConfig.DEBUG) Log.w(TAG, message + (error?.let { " (${it.javaClass.simpleName})" } ?: ""))
    }
}
