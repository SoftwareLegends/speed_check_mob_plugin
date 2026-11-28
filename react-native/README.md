# fastlink-speedtest-expo (Android)

Expo module wrapping `fastlink-speedtest-core`.

```ts
import { startTest, stopTest, addStateListener } from 'fastlink-speedtest-expo';
const sub = addStateListener((e) => console.log(e.phase, e.currentMbps));
const r = await startTest({ baseUrl, username, password, overallTimeoutMs: 180000 }); // {download, upload, ping, jitter}
stopTest(); // rejects startTest with code CANCELLED
sub.remove();
```
Config comes from the caller at runtime; never commit credentials. `reportIntervalMs` throttles progress events.

## Expo config plugin (`npx expo prebuild`)
Add the plugin to `app.json` / `app.config.ts`. No manual Gradle edits are needed:
```json
{ "expo": { "plugins": [["fastlink-speedtest-expo", { "coreVersion": "1.0.2" }]] } }
```
On prebuild it adds the following, each exactly once (safe to re-run):
- `maven { url 'https://jitpack.io' }` to `android/build.gradle` `allprojects.repositories` (skipped if JitPack is already declared).
- The `fastlink-speedtest-core` dependency to `android/app/build.gradle` (skipped when the app includes the core as a local project).
- `FASTLINK_VERSION=<coreVersion>` to `android/gradle.properties` (default `1.0.2`). The module and the app dependency both read it.
- `INTERNET` and `ACCESS_NETWORK_STATE` permissions.

The only prop is `coreVersion`. **Credentials and the base URL are not plugin props.** Anything in app config can end up inside the APK, so the plugin throws if `baseUrl`, `username`, `password`, `credentials` or `token` are passed. The app reads them at runtime (from its own API or env) and passes them to `startTest({ baseUrl, username, password, ... })`.

Only Groovy `build.gradle` files are supported (the Expo template default). The plugin is compiled from `plugin/src` to `plugin/build` by `npm run build:plugin` (this also runs on `prepare` and before `npm test`).

## Native dependency
- Development: include this repo's root project in the app (`include(":fastlink-speedtest-core")`, projectDir -> repo root); the module uses the local project.
- Consumers: JitPack `com.github.SoftwareLegends.speed_check_mob_plugin:fastlink-speedtest-core:<FASTLINK_VERSION>` (add `maven { url 'https://jitpack.io' }`).

Not build-verified in an Expo app yet (no emulator/Expo app on the build server); Kotlin mapping logic is unit-tested in core (`SpeedTestEventMapperTest`), TS with Jest.
