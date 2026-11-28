package com.speedtest.sdk.net

import com.speedtest.sdk.SpeedTestException
import java.io.IOException

/** A measurement call got a non-2xx response; its result must not count. */
class HttpStatusException(val code: Int, message: String) : IOException(message)

/**
 * Exception for a non-2xx response to [endpoint]: an authentication [SpeedTestException]
 * for 401/403 (retrying cannot help), otherwise an [HttpStatusException].
 */
internal fun httpFailure(endpoint: String, code: Int): Exception =
    if (code == 401 || code == 403) {
        SpeedTestException(
            SpeedTestException.Reason.AUTH_FAILED,
            "$endpoint returned $code: authentication failed, check the SDK credentials",
        )
    } else {
        HttpStatusException(code, "$endpoint returned $code")
    }

internal fun Throwable.isAuthFailure(): Boolean =
    this is SpeedTestException && reason == SpeedTestException.Reason.AUTH_FAILED
