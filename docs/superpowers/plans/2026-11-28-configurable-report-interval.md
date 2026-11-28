# Configurable Report Interval Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Let callers control download/upload state reporting cadence while rejecting invalid speed-test configuration at construction time.

**Architecture:** Add a backward-compatible `reportIntervalMs` property to the public configuration model and validate all connection and timeout invariants in its initializer. Thread the interval through the internal orchestrator into both engines, whose existing timestamp-based scorer remains independent of cadence.

**Tech Stack:** Kotlin 1.9.22, kotlinx-coroutines 1.7.3, OkHttp MockWebServer, JUnit 4, Android Gradle Plugin.

**Spec:** FAS-337 issue description.

## Global Constraints

- Default report interval remains `200` ms; supported values are inclusive `100..2000` ms.
- `baseUrl` must be an absolute `http` or `https` URL with a host.
- Phase and request timeouts must be positive; overall timeout must cover ping + download + upload budgets.
- Existing `SpeedTestConfig(baseUrl = ...)` calls remain source compatible.
- `./gradlew lint test` must pass before review.

## Review Focus

- Whitespace-only, malformed, and hostless HTTP URLs must be rejected before OkHttp is constructed.
- Boundary intervals of 100 and 2,000 ms must be accepted; adjacent values must fail clearly.
- Large timeout values must not let arithmetic overflow bypass the overall-timeout invariant.
- A configured cadence must reach both download and upload engines, not merely be stored in config.
- Scoring must remain time-weighted when state samples arrive at a cadence other than 200 ms.

---

### Task 1: Public configuration validation

**Files:**
- Modify: `fastlink-speedtest-core/src/main/kotlin/com/speedtest/sdk/SpeedTestConfig.kt`
- Create: `fastlink-speedtest-core/src/test/kotlin/com/speedtest/sdk/SpeedTestConfigTest.kt`

**Interfaces:**
- Produces: `SpeedTestConfig.reportIntervalMs: Long`, defaulting to `200L`.
- Produces: constructor failures as `IllegalArgumentException` with parameter-specific messages.

- [ ] **Step 1: Write failing configuration tests**

Assert that the default remains 200, both interval endpoints are accepted, empty/non-HTTP URLs and negative timeouts throw messages naming the invalid parameter, and an overall budget smaller than the three phase budgets throws a message naming `overallTimeoutMs`.

- [ ] **Step 2: Run the focused test to verify it fails**

Run: `./gradlew :fastlink-speedtest-core:testDebugUnitTest --tests com.speedtest.sdk.SpeedTestConfigTest`
Expected: FAIL because `reportIntervalMs` and validation do not yet exist.

- [ ] **Step 3: Implement validated `SpeedTestConfig` properties**

Add KDoc and `init` checks for a host-bearing `http`/`https` URL, positive phase/request/overall timeouts, inclusive report interval bounds, and an overflow-safe phase-budget comparison.

- [ ] **Step 4: Run the focused test to verify it passes**

Run: `./gradlew :fastlink-speedtest-core:testDebugUnitTest --tests com.speedtest.sdk.SpeedTestConfigTest`
Expected: PASS.

### Task 2: Engine cadence propagation and documentation

**Files:**
- Modify: `fastlink-speedtest-core/src/main/kotlin/com/speedtest/sdk/engine/DownloadEngine.kt`
- Modify: `fastlink-speedtest-core/src/main/kotlin/com/speedtest/sdk/engine/UploadEngine.kt`
- Modify: `fastlink-speedtest-core/src/main/kotlin/com/speedtest/sdk/engine/TestOrchestrator.kt`
- Create: `fastlink-speedtest-core/src/test/kotlin/com/speedtest/sdk/SpeedTestReportIntervalTest.kt`
- Modify: `USAGE.md`

**Interfaces:**
- Consumes: `SpeedTestConfig.reportIntervalMs` from Task 1.
- Produces: both engines delay by their caller-supplied interval; `SpeedTestClient` exposes that behavior via its state flow.

- [ ] **Step 1: Write the failing cadence integration test**

Against a MockWebServer that continuously supplies ranged download responses, create `SpeedTestClient(SpeedTestConfig(baseUrl, downloadTimeoutMs = 3_000, reportIntervalMs = 500))`, count `Downloading` callbacks for `runDownloadOnly`, and assert 5 through 7 emissions.

- [ ] **Step 2: Run the focused test to verify it fails**

Run: `./gradlew :fastlink-speedtest-core:testDebugUnitTest --tests com.speedtest.sdk.SpeedTestReportIntervalTest`
Expected: FAIL because the 200 ms engine delays remain hard-coded.

- [ ] **Step 3: Thread the configured interval into both engines**

Give the engine constructors a `reportIntervalMs` argument with a 200 ms default for internal source compatibility, replace each hard-coded delay, and pass the config value from `TestOrchestrator`.

- [ ] **Step 4: Document and verify the behavior**

Add `reportIntervalMs` and constraints to the usage configuration table, run the focused test, then run `./gradlew lint test`.
