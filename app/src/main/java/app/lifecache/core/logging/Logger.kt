package app.lifecache.core.logging

import android.util.Log
import app.lifecache.BuildConfig

// Log counts and class names only, never titles, text, paths or coordinates.
object Logger {
    private const val TAG = "LifeCache"

    fun d(message: String) {
        if (BuildConfig.DEBUG) Log.d(TAG, message)
    }

    fun w(message: String, error: Throwable? = null) {
        if (BuildConfig.DEBUG) Log.w(TAG, message + (error?.let { " (${it.javaClass.simpleName})" } ?: ""))
    }
}
