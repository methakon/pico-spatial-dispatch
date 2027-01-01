# PICO Spatial Dispatch

Policy-gated spatial incident command board scaffold for **Build with AI — PICO Space Program** (`https://pico-space-program.devpost.com/`, deadline **Feb 1, 2027, 12:00 PM PST**).

It brings the same safety contract used across the dispatch suite to PICO OS 6 Spatial UI panels:
1. **Policy gate before execution:** rollback actions are blocked when a service's error rate is at or below its threshold.
2. **Staged two-step confirmation:** actions stage against an `expectedVersion` and require explicit confirm or cancel before mutating state.
3. **Tamper-evident audit trail:** every confirmed execution mints a SHA-256 hash-chained receipt anchored at a 64-zero genesis hash.

## Important Caveats Before Submitting

- **Cash prize eligibility:** India is **excluded from individual cash prizes** under the PICO Space Program rules. To claim cash prizes, form a team whose eligible team lead resides in an approved jurisdiction (e.g., US, UK, EU, or Canada excluding Quebec).
- **Local hardware note:** Low-memory or legacy GPUs (such as GeForce GT 730 on `nouveau` with 15 GiB RAM) cannot run the local PICO XR emulator smoothly. Use the zero-GPU HTML preview for fast iteration and test the full PICO Spatial build on a capable workstation or physical PICO device.

## Project Structure

```text
android/app/
  build.gradle.kts                                         # Reference PICO Spatial SDK (BOM 6.3.4) config
  src/main/java/dev/lekh/picodispatch/core/
    SpatialDispatchEngine.kt                               # Pure Kotlin policy gate + SHA-256 chain engine
  src/test/java/dev/lekh/picodispatch/core/
    SpatialDispatchEngineTest.kt                           # JUnit 4 tests for gating, confirm/cancel, tamper detection
preview/
  index.html                                               # Zero-GPU floating glass spatial panel preview
  styles.css
  app.js                                                   # Browser mirror of SpatialDispatchEngine using Web Crypto
.github/workflows/ci.yml                                   # JS syntax check + basic secret scan
```

## Quick Start: Zero-GPU Spatial Preview

Open `preview/index.html` directly or serve it locally:

```bash
python3 -m http.server 8098 --directory preview
```

Then visit `http://127.0.0.1:8098/`:
- Try clicking **Stage Rollback** on `auth-gateway` (healthy) — blocked by the policy gate.
- Click **Stage Rollback** on `payments-api` (degraded) — stages the action, then **Confirm** to execute and append a SHA-256 receipt.

Check JS syntax:

```bash
node --check preview/app.js
```

## Wiring Into the Official PICO Spatial SDK (`pico-cli`)

`android/app/build.gradle.kts` is a reference Gradle configuration pinning `com.pico.spatial:bom:6.3.4` (`core`, `foundation`, and `ui:{foundation,platform,design}`). To bootstrap the full Android wrapper and vendor Maven repositories from your PICO SDK install:

```bash
pico-cli project create --sdk-type spatial --template planar
pico-cli project configure
```

Then copy `android/app/src/main/java/dev/lekh/picodispatch/core/SpatialDispatchEngine.kt` and `SpatialDispatchEngineTest.kt` into the generated app module and bind your planar/spatial panel controls to `stage()`, `confirm()`, `cancel()`, and `verifyChain()`.

## Verification

- JS syntax: `node --check preview/app.js`
- Kotlin tests: run `./gradlew test` inside the `pico-cli`-generated Android project (with vendor Maven repositories configured).

## License

MIT © 2027 Swarna Sekhar Dhar
