# CARE test and verification report (v1.2)

Environment: Linux container, JDK 21 runtime, Kotlin 1.9.24 compiler, JUnit 4.13.2.
**No Android device, emulator, Gradle/Android SDK build or internet access to the face model files was available.**
This report separates three different kinds of evidence. Do not mix them up.

## A. Deterministic logic tests (JVM, no phone): 80 / 80 passed

Run: `kotlinc` for `game-core`, then JUnit. The same tests run in CI with `./gradlew :game-core:test`.

| Area | What is covered |
|---|---|
| Messages, weapons | Codec round trip and malformed-input rejection; spec weapon values; damage falloff; weapon file parsing |
| Match engine | Teams, ready/start rules, hit/damage/ammo, duplicate/out-of-order/stale event rejection, cooldown/range/friendly rules, single elimination, respawn, shield, match end rules, reload/switch, reconnect, 24-player roster and snapshot size, rematch |
| Tracking maths | Distance from marker size, confidence states, jump rejection, duplicate marker IDs, gyro-assisted prediction, targeting rules, **landscape orientation maths for both landscape directions (ROTATION_90 and ROTATION_270)**, wide-frame mapping |
| Networking | Host + 2 clients over real loopback sockets (join, ready, start, fire, convergence, duplicate suppression, host-leaves), wrong-code rejection, garbage input, UDP discovery, broadcast maths |
| Assets | Weapon config equals defaults; feature file well-formed; 24 marker images present; model checksums agree across app, script and docs |
| Face system **logic** | See section B |

## B. Face system: what the passing tests do and do NOT prove

35 face tests pass. **They use synthetic numbers** (random vectors built to have chosen cosine similarities), not real faces and not the YuNet/SFace networks.
They prove only that the *decision logic around* embeddings behaves as designed:
unknown and below-threshold faces are never named; close competitors are rejected as ambiguous; two faces claiming one identity are rejected; votes
are required before an identity is shown; HIGH/MEDIUM/LOW/UNKNOWN/LOST transitions; consent gating, deletion, withdrawal and retention; roster mapping to the same player ID as markers;
mode switching; rate limiting of embeddings; enrollment pose/quality gates (on synthetic samples); a template codec round trip.

They say **nothing** about: whether the real models separate real people reliably, false accept / false reject rates, recognition range, lighting/pose robustness, speed on a phone, or battery.
**No accuracy, range, FPS or battery figure for face recognition exists or is claimed.** The face user interface is hidden for this milestone (`Features.FACE_UI = false`).

## C. Things that were NOT done here, and why

| Item | Status |
|---|---|
| Real YuNet / SFace inference (desktop or phone) | **Not run.** The two model files are served through Git LFS from a host this environment cannot reach, so they could not be downloaded, bundled in the ZIP, or executed. See `MODELS.md`. |
| Face recognition on Realme C61 / vivo Y03 | **Not tested.** Checklist in `PHONE_TEST_PLAN.md`. |
| Gradle / APK build of this version | **Not run here.** The build log must come from the GitHub Actions run (the workflow now publishes a summary and logs). The earlier v1.0 APK did build and install on your phone. |
| Landscape / wide camera / new HUD layout on a phone | Not seen on a phone. Orientation maths is unit-tested; camera API calls were checked against the androidx source on GitHub. |
| Genuine 3D weapons, ADS, real scope, gun sounds | **Not implemented** in this version (see FEATURES). |

## D. Compile checks that ran
* All `game-core` sources and tests compile with `kotlinc`.
* All `app/` sources compile with `kotlinc` against the real Android API 30 `android.jar`, the **real OpenCV 4.9.0 Java sources**, and small stand-ins for CameraX/AppCompat signatures. CameraX's `ResolutionSelector`/`AspectRatioStrategy`/`ResolutionStrategy` signatures were verified against the androidx sources on GitHub; the stand-ins prove nothing else about CameraX.
* Workflow YAML parses; its static project checks (landscape manifest, no location permission, no removed-system references) were run against this tree and pass.

## E. Removal check
The removed vehicle system and everything it needed (GPS location code and permissions, its protocol messages, controls, HUD parts, loadout choices, tests and documentation) are gone from the source tree.
The CI workflow fails the build if a landscape lock is missing, a location permission appears, or a reference to the removed system returns.

## Milestone B1 (21 Dec 2026)
- Static checks (portrait manifest, landscape switch, portrait restore, no location permission, removed controls absent from code): passed in the build environment.
- game-core compiled with kotlinc 1.9.24; JUnit run: 84 tests, 79 passed, 5 failed. All 5 failures are NetLoopbackTest socket tests in this sandbox, whose loopback is intercepted (a raw Java loopback socket test received wrong bytes and timed out; Gradle daemon communication fails the same way). Networking code was not changed in B1. These 5 must be re-run in GitHub Actions, where the workflow runs :game-core:test.
- New PreviewTransformTest (4 tests): passed.
- Gradle/APK build in this sandbox: blocked by the same loopback interception (Gradle daemon cannot communicate). APK build must be verified by the GitHub Actions run; see VERIFICATION_LOGS.txt for the manual compile attempt result.
- Physical-device tests: NOT RUN. Awaiting Ajmal on Realme C61 and vivo Y03 (docs/PHONE_TEST_PLAN_B1.md).
- app sources compiled with kotlinc 1.9.24 against android-34 + real CameraX/AppCompat/Core/OpenCV classes: passed (warnings only). Full Gradle APK build blocked in sandbox by loopback interception; GitHub Actions is the APK path.
