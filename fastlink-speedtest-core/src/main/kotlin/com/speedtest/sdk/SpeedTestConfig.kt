package com.speedtest.sdk

import java.net.URI

/**
 * Configuration for the SpeedTest SDK.
 *
 * @param baseUrl The base URL of the speed test server (e.g., "https://speed.example.com")
 * @param username Optional HTTP Basic Auth username
 * @param password Optional HTTP Basic Auth password
 * @param pingTimeoutMs Maximum duration for the ping phase in milliseconds
 * @param downloadTimeoutMs Maximum duration for the download phase in milliseconds
 * @param uploadTimeoutMs Maximum duration for the upload phase in milliseconds
 * @param requestTimeoutMs Per-request timeout in milliseconds
 * @param overallTimeoutMs Timeout for the entire test in milliseconds
 * @param protocol HTTP protocol for measurement calls. Default HTTP/1.1 so each worker uses its own TCP
 *   connection (HTTP/2 would multiplex all workers on one connection). Supported: HTTP_1_1, HTTP_2 (TLS only),
 *   H2_PRIOR_KNOWLEDGE (cleartext h2c servers only).
 * @param reportIntervalMs Interval between download and upload progress reports in milliseconds
 * @param logLevel Minimum severity to forward to [logger]; defaults to [SpeedTestLogLevel.NONE]
 * @param logger Optional destination for SDK log events
 */
data class SpeedTestConfig(
    val baseUrl: String,
    val username: String? = null,
    val password: String? = null,
    val pingTimeoutMs: Long = 5_000,
    val downloadTimeoutMs: Long = 30_000,
    val uploadTimeoutMs: Long = 30_000,
    val requestTimeoutMs: Long = 30_000,
    val overallTimeoutMs: Long = 120_000,
    val protocol: SpeedTestProtocol = SpeedTestProtocol.HTTP_1_1,
    val reportIntervalMs: Long = DEFAULT_REPORT_INTERVAL_MS,
    val logLevel: SpeedTestLogLevel = SpeedTestLogLevel.NONE,
    val logger: SpeedTestLogger? = null,
) {
    init {
        val uri = try {
            URI(baseUrl)
        } catch (exception: Exception) {
            throw IllegalArgumentException("baseUrl must be an absolute http(s) URL with a host", exception)
        }

        require(uri.scheme.equals("http", ignoreCase = true) || uri.scheme.equals("https", ignoreCase = true)) {
            "baseUrl must use http or https"
        }
        require(!uri.host.isNullOrBlank()) { "baseUrl must include a host" }
        require(pingTimeoutMs > 0) { "pingTimeoutMs must be positive" }
        require(downloadTimeoutMs > 0) { "downloadTimeoutMs must be positive" }
        require(uploadTimeoutMs > 0) { "uploadTimeoutMs must be positive" }
        require(requestTimeoutMs > 0) { "requestTimeoutMs must be positive" }
        require(overallTimeoutMs > 0) { "overallTimeoutMs must be positive" }
        require(reportIntervalMs in MIN_REPORT_INTERVAL_MS..MAX_REPORT_INTERVAL_MS) {
            "reportIntervalMs must be between $MIN_REPORT_INTERVAL_MS and $MAX_REPORT_INTERVAL_MS"
        }

        require(pingTimeoutMs <= overallTimeoutMs) {
            "overallTimeoutMs must be at least pingTimeoutMs + downloadTimeoutMs + uploadTimeoutMs"
        }
        val remainingAfterPing = overallTimeoutMs - pingTimeoutMs
        require(downloadTimeoutMs <= remainingAfterPing) {
            "overallTimeoutMs must be at least pingTimeoutMs + downloadTimeoutMs + uploadTimeoutMs"
        }
        val remainingAfterDownload = remainingAfterPing - downloadTimeoutMs
        require(uploadTimeoutMs <= remainingAfterDownload) {
            "overallTimeoutMs must be at least pingTimeoutMs + downloadTimeoutMs + uploadTimeoutMs"
        }
    }

    /** Same as the generated data-class toString, but the password is masked so logs never leak it. */
    override fun toString(): String =
        "SpeedTestConfig(baseUrl=$baseUrl, username=$username, password=${if (password == null) "null" else "***"}, " +
            "pingTimeoutMs=$pingTimeoutMs, downloadTimeoutMs=$downloadTimeoutMs, uploadTimeoutMs=$uploadTimeoutMs, " +
            "requestTimeoutMs=$requestTimeoutMs, overallTimeoutMs=$overallTimeoutMs, protocol=$protocol, " +
            "reportIntervalMs=$reportIntervalMs)"

    companion object {
        const val DEFAULT_REPORT_INTERVAL_MS = 200L
        const val MIN_REPORT_INTERVAL_MS = 100L
        const val MAX_REPORT_INTERVAL_MS = 2_000L
    }
}

/** HTTP protocol used for measurement calls. */
enum class SpeedTestProtocol { HTTP_1_1, HTTP_2, H2_PRIOR_KNOWLEDGE }

/** SDK logging verbosity. [NONE] is the default; [ERROR] forwards warnings and errors; [DEBUG] forwards all SDK events. */
enum class SpeedTestLogLevel { NONE, ERROR, DEBUG }

/** Optional destination for SDK log events. The priority values match Android's `Log` constants. */
fun interface SpeedTestLogger {
    fun log(priority: Int, tag: String, message: String, throwable: Throwable?)
}
