package com.speedtest.sdk

import com.speedtest.sdk.engine.TestOrchestrator
import com.speedtest.sdk.model.PhaseResult
import com.speedtest.sdk.model.PingStats
import com.speedtest.sdk.model.TierSelector
import com.speedtest.sdk.util.PayloadCache
import com.speedtest.sdk.util.SdkLogger
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex

/**
 * Main entry point for the SpeedTest SDK.
 *
 * Usage:
 * ```kotlin
 * val client = SpeedTestClient(SpeedTestConfig(baseUrl = "https://speed.example.com"))
 * // Observe state for real-time UI updates
 * client.state.collect { state -> updateUI(state) }
 * // Run test
 * val result = client.runFullTest()
 * ```
 *
 * @param config Configuration for the speed test
 */
class SpeedTestClient(private val config: SpeedTestConfig) {

    private val logger = SdkLogger.forConfig(config.logLevel, config.logger)

    private val _state = MutableStateFlow<SpeedTestState>(SpeedTestState.Idle)

    /** Observe for real-time state updates during the test. */
    val state: StateFlow<SpeedTestState> = _state.asStateFlow()

    private val payloadCache = PayloadCache()
    private val orchestrator = TestOrchestrator(config, _state, payloadCache, logger)

    /** One test at a time per client; a second run* call fails fast instead of racing the first. */
    private val runLock = Mutex()

    @Volatile
    private var testJob: Job? = null

    /**
     * Run a full speed test: prewarm -> ping -> probe -> download -> upload.
     * Ends in [SpeedTestState.Finished], [SpeedTestState.Error], or [SpeedTestState.Idle] if cancelled.
     * @return The complete test result
     * @throws CancellationException if cancelled via [cancel]
     * @throws IllegalStateException if a test is already running on this client
     */
    suspend fun runFullTest(): SpeedTestResult = runExclusive("runFullTest", clearPayloads = true) {
        val result = orchestrator.runFullTest()
        logger.d(TAG, "runFullTest() complete — DL=${result.download.finalMbps} Mbps, UL=${result.upload.finalMbps} Mbps, Ping=${result.ping.avg} ms")
        result
    }

    /**
     * Run only the ping measurement phase.
     * Ends in [SpeedTestState.Idle] on success or cancel, [SpeedTestState.Error] on failure.
     * @throws IllegalStateException if a test is already running on this client
     */
    suspend fun runPingOnly(): PingStats = runExclusive("runPingOnly", clearPayloads = false, idleOnSuccess = true) {
        _state.value = SpeedTestState.Connecting
        val result = orchestrator.runPing()
        logger.d(TAG, "runPingOnly() complete — avg=${result.avg} ms, jitter=${result.jitter} ms")
        result
    }

    /**
     * Run only the download measurement phase.
     * Ends in [SpeedTestState.Idle] on success or cancel, [SpeedTestState.Error] on failure.
     * @param probeMbps Optional pre-determined probe speed. If null, a probe will be run.
     * @throws IllegalStateException if a test is already running on this client
     */
    suspend fun runDownloadOnly(probeMbps: Double? = null): PhaseResult = runExclusive("runDownloadOnly", clearPayloads = false, idleOnSuccess = true) {
        _state.value = SpeedTestState.Connecting
        val probeResult = probeMbps ?: orchestrator.runProbe()
        val tier = TierSelector.pickTier(probeResult)
        orchestrator.runDownload(tier, config.downloadTimeoutMs)
    }

    /**
     * Run only the upload measurement phase.
     * Ends in [SpeedTestState.Idle] on success or cancel, [SpeedTestState.Error] on failure.
     * @param probeMbps Optional pre-determined probe speed. If null, a probe will be run.
     * @throws IllegalStateException if a test is already running on this client
     */
    suspend fun runUploadOnly(probeMbps: Double? = null): PhaseResult = runExclusive("runUploadOnly", clearPayloads = true, idleOnSuccess = true) {
        _state.value = SpeedTestState.Connecting
        val probeResult = probeMbps ?: orchestrator.runProbe()
        val tier = TierSelector.pickTier(probeResult * 0.6)
        orchestrator.runUpload(tier, config.uploadTimeoutMs)
    }

    /**
     * Cancel a running test. The run* call throws [CancellationException] and the final state is
     * [SpeedTestState.Idle] (no [SpeedTestState.Error] is emitted for a cancel).
     */
    fun cancel() {
        logger.d(TAG, "cancel() called")
        testJob?.cancel()
        _state.value = SpeedTestState.Idle
    }

    private suspend fun <T> runExclusive(
        name: String,
        clearPayloads: Boolean,
        idleOnSuccess: Boolean = false,
        block: suspend () -> T,
    ): T {
        // Check before touching state, so a rejected call does not disturb the running test.
        check(runLock.tryLock()) { "$name: a speed test is already running on this client; call cancel() first" }
        try {
            logger.d(TAG, "$name() called — baseUrl=${config.baseUrl}")
            _state.value = SpeedTestState.Idle
            return coroutineScope {
                testJob = coroutineContext.job
                try {
                    // Single-phase runs have no Finished state: they end in Idle (terminal, documented).
                    block().also { if (idleOnSuccess) _state.value = SpeedTestState.Idle }
                } catch (e: CancellationException) {
                    // Workers are done once coroutineScope unwinds, so nothing can overwrite this.
                    _state.value = SpeedTestState.Idle
                    throw e
                } finally {
                    if (clearPayloads) payloadCache.clear()
                    testJob = null
                }
            }
        } finally {
            runLock.unlock()
        }
    }

    companion object {
        private const val TAG = "Client"
    }
}
