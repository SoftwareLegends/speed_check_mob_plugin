# Fastlink SpeedTest — Usage Guide

Fastlink SpeedTest ships as two artifacts under one brand. **Pick one** based on your needs:

| Artifact | When to pick it |
|---|---|
| **`fastlink-speedtest-core`** | You want the headless engine and will build your own UI. |
| **`fastlink-speedtest-ui`**   | You want the drop-in Jetpack Compose screen. Automatically pulls `core` transitively. |

You never need both — `ui` already depends on `core`.

---

## 1. Add the dependency

Distribution is **JitPack only**. Add the JitPack repository (in `settings.gradle.kts`):

```kotlin
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven("https://jitpack.io")
    }
}
```

Then add **one** of these to your app module's `build.gradle.kts` (`<tag>` = a release tag of this repo, e.g. `1.0.3`):

```kotlin
dependencies {
    // Option A — UI included (recommended for quick integration)
    implementation("com.github.SoftwareLegends.speed_check_mob_plugin:fastlink-speedtest-ui:<tag>")

    // Option B — Engine only (build your own UI)
    implementation("com.github.SoftwareLegends.speed_check_mob_plugin:fastlink-speedtest-core:<tag>")
}
```

Releases are git tags (Bilal tags them); JitPack builds the tag on first request and uses the tag as the version. See [PUBLISHING.md](PUBLISHING.md) for the release flow.

Requirements:
- `minSdk` 24+
- Kotlin 1.9+, JDK 17
- Internet permission in your app manifest:

```xml
<uses-permission android:name="android.permission.INTERNET"/>
```

---

## 2. Using `speedtest-core` (headless)

```kotlin
import com.speedtest.sdk.SpeedTestClient
import com.speedtest.sdk.SpeedTestConfig
import kotlinx.coroutines.launch

class MainViewModel : ViewModel() {

    private val client = SpeedTestClient(
        SpeedTestConfig(
            baseUrl = "https://speed.example.com",
            // optional:
            username = "user",
            password = "pass",
            downloadTimeoutMs = 30_000,
            uploadTimeoutMs   = 30_000,
            reportIntervalMs  = 500,
        )
    )

    init {
        // Observe live state for progress UI
        viewModelScope.launch {
            client.state.collect { state ->
                // state is a sealed SpeedTestState (Idle / Pinging / Downloading / ...)
            }
        }
    }

    fun start() = viewModelScope.launch {
        val result = client.runFullTest()
        // result.ping.avg, result.download.finalMbps, result.upload.finalMbps
    }

    fun stop() = client.cancel()
}
```

Run a single phase only:

```kotlin
val ping     = client.runPingOnly()                       // PingStats
val download = client.runDownloadOnly()                   // PhaseResult
val upload   = client.runUploadOnly(probeMbps = 50.0)     // PhaseResult
```

State and lifecycle rules:

- **One test at a time per client.** Calling any `run*()` while a test is running throws
  `IllegalStateException("... already running ...")` and does not disturb the running test.
- **`cancel()`** cancels the running test (including in-flight HTTP calls). The `run*()` call
  throws `CancellationException`, and the final state is `Idle`. No `Error` state is emitted for a cancel.
- **Terminal states:** `runFullTest()` ends in `Finished` or `Error`. The single-phase runs
  (`runPingOnly` / `runDownloadOnly` / `runUploadOnly`) end in `Idle` on success (use the returned
  value) or `Error` on failure.

### Errors

Failures reach you in two ways: the `run*()` call throws, and `client.state` becomes
`SpeedTestState.Error(phase, throwable)` (`phase` is `"ping"`, `"probe"`, `"download"`, `"upload"` or `"timeout"`).
A cancel is **not** an error (see above).

| Throwable | When |
|---|---|
| `SpeedTestException(Reason.NO_PING_SAMPLES)` | Every ping request failed. |
| `SpeedTestException(Reason.NO_DATA_TRANSFERRED)` | A probe/download/upload phase moved zero bytes (for upload: the server accepted nothing, i.e. only non-2xx responses). |
| `SpeedTestException(Reason.AUTH_FAILED)` | HTTP 401/403 from the server; retrying cannot help. |
| `SpeedTestTimeoutException(timeoutMs)` | `runFullTest()` exceeded `overallTimeoutMs`. |
| `IllegalStateException` | A `run*()` was started while another test runs on the same client. |
| `IOException` subclasses | Network failures. |

```kotlin
try {
    val result = client.runFullTest()
} catch (e: SpeedTestTimeoutException) {
    // took longer than config.overallTimeoutMs
} catch (e: SpeedTestException) {
    when (e.reason) {
        SpeedTestException.Reason.AUTH_FAILED -> { /* check username / password */ }
        SpeedTestException.Reason.NO_PING_SAMPLES,
        SpeedTestException.Reason.NO_DATA_TRANSFERRED -> { /* server unreachable or unusable */ }
    }
} catch (e: CancellationException) {
    throw e // always rethrow cancellation
}
```

### State machine

```
Idle -> Connecting -> MeasuringPing -> Probing -> Downloading -> Uploading -> Finished
                          any phase failure -> Error(phase, throwable)
                          cancel()          -> Idle
```

`Idle`, `Finished` and `Error` are terminal. Starting a new run resets the state to `Idle` first.
Rejected calls (already running) do not change the state.

### HTTP protocol

`SpeedTestConfig.protocol` selects the HTTP version used for measurement calls:

| Value | Behaviour |
|---|---|
| `HTTP_1_1` (default) | One TCP connection per worker, so parallel workers measure real aggregate throughput. |
| `HTTP_2` | HTTP/2 over TLS (falls back to HTTP/1.1). On a cleartext `http://` URL it falls back to HTTP/1.1 and logs a warning. All workers then share one multiplexed connection. |
| `H2_PRIOR_KNOWLEDGE` | Cleartext h2c, only for servers that speak it. |

### Logging

SDK logging is disabled by default. To receive phase-level diagnostic events, supply a logger and
set `logLevel = SpeedTestLogLevel.DEBUG`; `ERROR` forwards only errors. The SDK never emits a log
line per download/upload chunk or ping sample. Each `SpeedTestClient` owns its upload payload cache,
so clearing one completed client does not affect an upload running on another client.

```kotlin
SpeedTestConfig(
    baseUrl = "https://speed.example.com",
    logLevel = SpeedTestLogLevel.DEBUG,
    logger = SpeedTestLogger { priority, tag, message, throwable ->
        android.util.Log.println(priority, tag, message)
    },
)
```

---

## 3. Using `speedtest-ui` (drop-in Compose screen)

`speedtest-ui` needs no DI framework: `SpeedTestScreen` uses a plain AndroidX `viewModel()` (Hilt is not required, and not pulled in).

```kotlin
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.speedtest.sdk.SpeedTestConfig
import com.speedtest.sdk.ui.SpeedTestScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            SpeedTestScreen(
                config = SpeedTestConfig(baseUrl = "https://speed.example.com"),
                onFinished = { result ->
                    Log.d("SpeedTest", "DL=${result.download.finalMbps} Mbps")
                }
            )
        }
    }
}
```

That's it — the composable handles state collection, the gauge animation, ping display, and the final summary.

---

## 4. Configuration reference

| Field | Default | Description |
|---|---|---|
| `baseUrl` | required | Speed-test server base URL |
| `username` / `password` | `null` | Optional HTTP Basic Auth |
| `pingTimeoutMs` | `5_000` | Ping phase timeout |
| `downloadTimeoutMs` | `30_000` | Download phase timeout |
| `uploadTimeoutMs` | `30_000` | Upload phase timeout |
| `requestTimeoutMs` | `30_000` | Per-request OkHttp timeout |
| `overallTimeoutMs` | `120_000` | Hard ceiling for the entire test |
| `reportIntervalMs` | `200` | Download/upload state reporting interval; must be 100–2,000 ms |
| `protocol` | `HTTP_1_1` | `SpeedTestProtocol`: `HTTP_1_1`, `HTTP_2`, `H2_PRIOR_KNOWLEDGE` (see above) |
| `logLevel` | `NONE` | `SpeedTestLogLevel`: `NONE`, `ERROR`, `DEBUG` |
| `logger` | `null` | `SpeedTestLogger` receiving SDK log events; if null and `logLevel` is set, logs go to Logcat (tag `SpeedTestSDK`) |

`SpeedTestConfig` throws `IllegalArgumentException` for invalid values. Its `toString()` masks the password.

`baseUrl` must be an absolute `http` or `https` URL with a host. Every timeout must be positive, and `overallTimeoutMs` must cover the combined ping, download, and upload timeouts.

---

## 5. Server contract

The SDK expects a server exposing the standard speed-test endpoints used by `SpeedTestApiClient` (`/health`, `/files`, `/download/{file}`, `/upload`). Point `baseUrl` at any compatible deployment.

---

## 6. Troubleshooting

- **Compose version mismatch**: `speedtest-ui` is built against Compose Compiler `1.5.8`. Use Kotlin `1.9.22+`.
- **Test never starts**: confirm `INTERNET` permission and that `baseUrl` is reachable from the device.
