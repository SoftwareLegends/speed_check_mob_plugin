# Configurable Logging and Per-client Payload Cache Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make SDK logging opt-in and client-scoped, and prevent one client's upload cleanup from affecting another client.

**Architecture:** `SpeedTestConfig` exposes a public `SpeedTestLogLevel` and optional `SpeedTestLogger`. Each `SpeedTestClient` creates an internal filtered logger which is injected into its network and engine collaborators. `PayloadCache` becomes an instance owned by the client and passed to upload workers through the orchestrator.

**Tech Stack:** Kotlin 1.9.22, Android library, JUnit 4.13.2, MockWebServer 4.12.0.

**Spec:** FAS-324 issue description.

## Global Constraints

- Default log level is `NONE`; accepted levels are `NONE`, `ERROR`, and `DEBUG`.
- Debug output must contain phase start/end events but no per-sample or per-chunk lines.
- Logger tests reset the global legacy sink after each test and assert priority and throwable forwarding.
- Payload data must be private to a `SpeedTestClient` and cleared only by that client.

## Review Focus

- Two simultaneous clients with different log settings must not suppress or enable each other’s logs.
- An error logger must receive the original throwable, not a stringified replacement.
- Existing positional `SpeedTestConfig` callers retain source compatibility by appending new fields.
- A client’s final cleanup must not invalidate payloads retained by another client.
- HTTP and worker-loop debug messages must not reintroduce per-request volume.

---

### Task 1: Public logging configuration and filtered logger

**Files:**
- Modify: `fastlink-speedtest-core/src/main/kotlin/com/speedtest/sdk/SpeedTestConfig.kt`
- Modify: `fastlink-speedtest-core/src/main/kotlin/com/speedtest/sdk/util/SdkLogger.kt`
- Modify: `fastlink-speedtest-core/src/test/kotlin/com/speedtest/sdk/SpeedTestConfigTest.kt`
- Modify: `fastlink-speedtest-core/src/test/kotlin/com/speedtest/sdk/SdkLoggerTest.kt`

**Interfaces:**
- Produces: `SpeedTestLogLevel`, `SpeedTestLogger`, and per-client internal logger methods `d`, `w`, `e`.

- [ ] Write failing configuration/logger tests for default `NONE`, debug filtering, and priority/throwable forwarding.
- [ ] Run the focused tests and confirm they fail for the missing API.
- [ ] Append `logLevel` and `logger` to `SpeedTestConfig`, and implement the filter without changing existing positional parameters.
- [ ] Add `@After` restoration for the legacy global sink test fixture.
- [ ] Re-run the focused tests and confirm they pass.

### Task 2: Inject logging and remove high-volume messages

**Files:**
- Modify: `fastlink-speedtest-core/src/main/kotlin/com/speedtest/sdk/SpeedTestClient.kt`
- Modify: `fastlink-speedtest-core/src/main/kotlin/com/speedtest/sdk/engine/*.kt`
- Modify: `fastlink-speedtest-core/src/main/kotlin/com/speedtest/sdk/net/*.kt`
- Test: `fastlink-speedtest-core/src/test/kotlin/com/speedtest/sdk/ConfigurableLoggingTest.kt`

**Interfaces:**
- Consumes: Task 1’s filtered logger.
- Produces: a client-scoped logger used by all client collaborators.

- [ ] Write failing MockWebServer tests proving default config emits no debug logs and `DEBUG` emits phase boundaries without sample/chunk messages.
- [ ] Run the focused test and confirm it fails before injection.
- [ ] Pass the client logger through orchestrator, APIs, and engines; delete per-sample/per-chunk debug calls.
- [ ] Re-run the focused test and confirm it passes.

### Task 3: Per-client upload payload cache

**Files:**
- Modify: `fastlink-speedtest-core/src/main/kotlin/com/speedtest/sdk/util/PayloadCache.kt`
- Modify: `fastlink-speedtest-core/src/main/kotlin/com/speedtest/sdk/SpeedTestClient.kt`
- Modify: `fastlink-speedtest-core/src/main/kotlin/com/speedtest/sdk/engine/TestOrchestrator.kt`
- Modify: `fastlink-speedtest-core/src/main/kotlin/com/speedtest/sdk/engine/UploadEngine.kt`
- Modify: `fastlink-speedtest-core/src/main/kotlin/com/speedtest/sdk/engine/UploadWorker.kt`
- Test: `fastlink-speedtest-core/src/test/kotlin/com/speedtest/sdk/PayloadCacheTest.kt`

**Interfaces:**
- Produces: `PayloadCache` instances owned by one client.

- [ ] Write a failing cache-isolation test showing clearing cache A leaves cache B’s payload available.
- [ ] Run the focused test and confirm it fails because the cache is global.
- [ ] Convert `PayloadCache` to an instance and propagate the instance from client to workers.
- [ ] Re-run the focused test and confirm it passes.

### Task 4: Documentation and full verification

**Files:**
- Modify: `USAGE.md`
- Modify: `fastlink-speedtest-core/README.md` or existing module documentation if present
- Modify: `docs/superpowers/plans/2026-11-28-configurable-logging-and-payload-cache.md`

- [ ] Document default-off logging, logger configuration, and per-client cache lifetime.
- [ ] Run `./gradlew lint test` and record its summary.
- [ ] Review the branch diff for unintended API, logging, and concurrency changes.
