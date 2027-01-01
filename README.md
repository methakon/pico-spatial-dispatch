# PICO Spatial Dispatch

[![CI](https://github.com/methakon/pico-spatial-dispatch/actions/workflows/ci.yml/badge.svg)](https://github.com/methakon/pico-spatial-dispatch/actions/workflows/ci.yml)
![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)
![Kotlin](https://img.shields.io/badge/Kotlin-2.0.21-7F52FF.svg)

Policy-gated spatial incident command board for **Build with AI — PICO Space Program** (`https://pico-space-program.devpost.com/`, deadline **Feb 1, 2027, 12:00 PM PST**).

It enforces the same safety contract across **Kotlin JVM (`:core`)**, **PICO OS 6 Spatial UI (`:android:app`)**, and a **zero-GPU browser preview (`preview/`)**:
1. **Policy gate before staging:** rollbacks are blocked when error rate is within SLO (`errorRatePct <= maxErrorRatePct`); pause/resume validate current service state.
2. **Two-step confirmation with optimistic concurrency:** actions stage against `expectedVersion` and reject stale writes (`STALE_VERSION`) if telemetry changes before confirmation.
3. **Tamper-evident audit trail:** every confirmed execution appends a SHA-256 hash-chained receipt anchored at a 64-zero genesis hash, using the exact canonical payload `prevHash|receiptId|action|targetId|operator|ts`.

![PICO Spatial Dispatch zero-GPU preview](docs/spatial-board-preview.png)

## Architecture

```mermaid
flowchart LR
    P1["Panel 01: Telemetry & Triggers"] --> E["SpatialDispatchEngine (:core)"]
    E -->|POLICY_BLOCKED| P2["Panel 02: Policy Gate & Confirm"]
    E -->|STAGED + expectedVersion| P2
    P2 -->|Confirm / Cancel| E
    E -->|STALE_VERSION check| P2
    E -->|EXECUTED + SHA-256 receipt| P3["Panel 03: Audit Receipts & Verifier"]
    P3 -->|verifyChainDetailed| R["VALID / brokenIndex + reason"]
```

## Project Structure

```text
core/                                      # Pure Kotlin JVM module (CI-compiled & tested)
  build.gradle.kts
  src/main/kotlin/dev/lekh/picodispatch/core/
    SpatialDispatchEngine.kt               # Policy gate, OCC staging, SHA-256 chain & JSON export
    DispatchCli.kt                         # Runnable JVM CLI demo (`:core:run`)
  src/test/kotlin/dev/lekh/picodispatch/core/
    SpatialDispatchEngineTest.kt           # 8 JUnit 4 tests (deterministic hash, OCC, tamper index)
android/app/                               # PICO OS 6 Spatial SDK module (opt-in via pico-cli)
  build.gradle.kts                         # Depends on :core + com.pico.spatial:bom:6.3.4
  src/main/AndroidManifest.xml
  src/main/java/dev/lekh/picodispatch/
    SpatialDispatchApp.kt                  # SpatialApp.init() entry point
    ui/DispatchPanels.kt                   # Reference 3-panel Planar WindowContainer layout
preview/                                   # Zero-GPU interactive glass panel mirror
  engine.js                                # Browser/Node ES module matching :core hash contract
  app.js                                   # DOM wiring, spike/conflict/tamper controls, JSON export
  index.html
  styles.css
  test-engine.mjs                          # 7 Node unit tests verifying canonical parity
docs/
  spatial-board-preview.png                # Headless Chrome screenshot of the preview
.github/workflows/ci.yml                   # Kotlin :core:test + :core:run + JS tests + secret scan
```

## Quick Start

### 1. Run the Kotlin core tests & CLI demo (no headset required)

```bash
gradle :core:test
gradle :core:run
```

### 2. Run the zero-GPU spatial preview & JS parity tests

```bash
node --test preview/test-engine.mjs
node preview/verify-receipts.mjs pico-spatial-dispatch-receipts.json
python3 -m http.server 8098 --directory preview
```

Open `http://127.0.0.1:8098/`:
- Click **Stage Rollback** on `auth-gateway` (healthy) → `POLICY_BLOCKED`.
- Click **Inject Spike** on a healthy service to push it over SLO, then **Stage Rollback** → **Confirm Execute** (`Enter`) or **Cancel Staged** (`Esc`).
- While staged, click **Simulate Stale Conflict** then **Confirm Execute** → `STALE_VERSION`.
- After executing actions, click **Tamper Test** to mutate a receipt and watch the verifier pinpoint the exact `brokenIndex` (`HASH_MISMATCH`), or **Export JSON** (`pico-spatial-dispatch/v1`).

## Building the PICO OS 6 APK (`:android:app`)

Aligned with the official Track A reference (`XRBootcamp/pico-space-spatial-track`), Gradle pulls `com.pico.spatial:bom:6.0.0` from the public Volcengine Maven repository (`https://artifact.bytedance.com/repository/Volcengine`):

```bash
gradle :android:app:assembleDebug
```

GitHub Actions builds and uploads `app-debug.apk` as the **`pico-spatial-dispatch-debug-apk`** workflow artifact on every push to `main`.

To install on the official PICO emulator or a PICO Space Pro:

```bash
pico-cli app install ./android/app/build/outputs/apk/debug/app-debug.apk
pico-cli app launch dev.lekh.picodispatch
```

## Design & Credits

- **Figma design (6 frames, sober spatial UI):** `https://www.figma.com/design/TnccSc0EUJ2Io07AMzYWiO/pico-space-program`
- **UI/UX Design:** Mamata Rajbanshi Dhar
- **Engineering:** Swarna Sekhar Dhar

## Program & Hardware Notes

- **Cash prize eligibility:** Under the [Official Rules](https://pico-space-program.devpost.com/rules), individual cash-prize eligibility uses an allowlist (US, Canada excl. Quebec, EU/EEA, UK, Switzerland, Türkiye, and listed neighboring countries). Residents of India may participate on a team with an eligible Team Representative (prizes are awarded only to eligible members). Program **perks/AI credits** on `app.picospaceprogram.com` are open globally excluding comprehensive OFAC-sanctioned regions, while supplies last.
- **Submission rule:** Full Devpost entries require an installable APK plus a `< 3 min` public YouTube demo.
- **Hardware note:** Low-memory or legacy GPUs (e.g., GeForce GT 730 on `nouveau`, 15 GiB RAM) cannot run the local PICO XR emulator smoothly; develop and verify policy/audit logic via `:core` and `preview/`, then package the APK on a headset-capable machine.

## License

MIT © 2027 Swarna Sekhar Dhar
