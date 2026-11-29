# Changelog

## 1.1.0 (unreleased, branch `enhancement`)

### Fixed / changed
- FAS-318: new sustained-speed scorer (cumulative time from the top, ≥ 3 s) replaces 0.5 Mbps buckets; accurate at 0.7–900 Mbps. See `fastlink-speedtest-core/SCORING.md`.
- FAS-319: failures are surfaced instead of reported as 0 Mbps (`SpeedTestException`, `Reason.NO_PING_SAMPLES` / `NO_DATA_TRANSFERRED`); a cancel is never an `Error`.
- FAS-320: non-2xx responses are not counted as data; 401/403 fail at once with `Reason.AUTH_FAILED`.
- FAS-321: new `SpeedTestConfig.protocol` (`HTTP_1_1` default, `HTTP_2`, `H2_PRIOR_KNOWLEDGE`); one connection per worker by default.
- FAS-322: predictable lifecycle: `cancel()` ends in `Idle`, one run at a time per client (`IllegalStateException` otherwise), cancellable upload.
- FAS-323: `overallTimeoutMs` enforced (`SpeedTestTimeoutException`), hard ping deadlines, back-off on worker errors.
- FAS-324: configurable logging (`logLevel`, `logger`, default off); per-client upload payload cache.
- FAS-325: `speedtest-ui` no longer needs Hilt (plain AndroidX `viewModel()`).
- FAS-326: AGP / R8 update.
- FAS-337: configurable `reportIntervalMs` (100–2,000 ms) and `SpeedTestConfig` validation.
- FAS-368: `SpeedTestConfig.toString()` masks the password.
- FAS-329: JitPack-only publishing with explicit coordinates; see `PUBLISHING.md`.
- FAS-316 / FAS-317: green baseline and CI (`./gradlew lint test`).
- FAS-331: React Native / Expo module bridge.

### Docs
- FAS-328: `USAGE.md` (protocol, logging, errors, state machine), `SCORING.md`, `PUBLISHING.md`, this changelog.

## 1.0.2
- Initial JitPack release.
