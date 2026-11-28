package com.speedtest.sdk.util

import android.util.Log
import com.speedtest.sdk.SpeedTestLogLevel
import com.speedtest.sdk.SpeedTestLogger

/** Destination for SDK log lines. Replaceable so JVM unit tests don't need android.util.Log. */
internal interface LogSink {
    fun log(priority: Int, tag: String, message: String, throwable: Throwable?)
}

internal object AndroidLogSink : LogSink {
    override fun log(priority: Int, tag: String, message: String, throwable: Throwable?) {
        if (throwable != null) {
            Log.println(priority, tag, message + "\n" + Log.getStackTraceString(throwable))
        } else {
            Log.println(priority, tag, message)
        }
    }
}

/** Prints to stdout; used as the default in JVM unit tests. */
internal object PrintlnLogSink : LogSink {
    override fun log(priority: Int, tag: String, message: String, throwable: Throwable?) {
        println("$priority/$tag: $message" + (throwable?.let { " ($it)" } ?: ""))
    }
}

/**
 * Internal SDK logger. All debug logs use the tag "SpeedTestSDK".
 */
internal object SdkLogger {
    private const val TAG = "SpeedTestSDK"

    @Volatile
    internal var sink: LogSink = AndroidLogSink

    @Volatile
    private var level: SpeedTestLogLevel = SpeedTestLogLevel.NONE

    @Volatile
    private var clientLogger: SpeedTestLogger? = null

    fun configure(logLevel: SpeedTestLogLevel, logger: SpeedTestLogger?) {
        level = logLevel
        clientLogger = logger
    }

    fun reset() {
        level = SpeedTestLogLevel.NONE
        clientLogger = null
        sink = AndroidLogSink
    }

    fun d(subtag: String, message: String) {
        log(SpeedTestLogLevel.DEBUG, Log.DEBUG, subtag, message, null)
    }

    fun w(subtag: String, message: String, throwable: Throwable? = null) {
        log(SpeedTestLogLevel.DEBUG, Log.WARN, subtag, message, throwable)
    }

    fun e(subtag: String, message: String, throwable: Throwable? = null) {
        log(SpeedTestLogLevel.ERROR, Log.ERROR, subtag, message, throwable)
    }

    fun forConfig(logLevel: SpeedTestLogLevel, logger: SpeedTestLogger?): ClientLogger =
        ClientLogger(logLevel, logger)

    private fun log(requiredLevel: SpeedTestLogLevel, priority: Int, subtag: String, message: String, throwable: Throwable?) {
        if (level.ordinal < requiredLevel.ordinal) return
        val formatted = "[$subtag] $message"
        clientLogger?.log(priority, TAG, formatted, throwable) ?: sink.log(priority, TAG, formatted, throwable)
    }
}

/** Logger bound to one [com.speedtest.sdk.SpeedTestClient] configuration. */
internal class ClientLogger(
    private val logLevel: SpeedTestLogLevel,
    private val logger: SpeedTestLogger?,
) {
    fun d(subtag: String, message: String) = log(SpeedTestLogLevel.DEBUG, Log.DEBUG, subtag, message, null)
    fun w(subtag: String, message: String, throwable: Throwable? = null) =
        log(SpeedTestLogLevel.DEBUG, Log.WARN, subtag, message, throwable)
    fun e(subtag: String, message: String, throwable: Throwable? = null) =
        log(SpeedTestLogLevel.ERROR, Log.ERROR, subtag, message, throwable)

    private fun log(requiredLevel: SpeedTestLogLevel, priority: Int, subtag: String, message: String, throwable: Throwable?) {
        if (logger != null && logLevel.ordinal >= requiredLevel.ordinal) {
            logger.log(priority, TAG, "[$subtag] $message", throwable)
        }
    }

    private companion object { const val TAG = "SpeedTestSDK" }
}
