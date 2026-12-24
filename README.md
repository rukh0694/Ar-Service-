# CARE - Offline AR Multiplayer Game (Android)

Offline augmented-reality multiplayer game. The live camera is the battlefield, players are identified by printed **marker codes**,
weapons are virtual, and phones talk to each other over a local Wi-Fi or hotspot. No internet, account or cloud is used during a match.

## Current milestone (v1.4.0-c, Milestone C)
* **Portrait outside matches, landscape during matches** (V4.0 §5). Standard rear camera selected from Camera2 characteristics at **1.0x zoom**, natural field of view, letterboxed preview (no forced 16:9 crop). **Not yet verified on a physical device** — see `docs/PHONE_TEST_PLAN_B1.md`.
* Marker identification is the only identification used in matches.
* The Face Identity system (YuNet detection + SFace recognition, consent, encrypted templates, deletion, UNKNOWN/ambiguous rejection) is **kept in the source but its screens are hidden** (`Features.FACE_UI = false`) until the project is ready for that workflow.
* The vehicle/aerial system that existed in v1.0/v1.1 has been **permanently removed**, together with GPS/location permissions.
* **Not implemented yet** (next priorities): genuine 3D weapons, aim down sights (ADS), a real scope view, gun sounds. Today the HUD is a 2D canvas overlay and fire/hit use simple beeps.

## Honest status
* The v1.0 Marker Mode APK built and installed on your phone. **This version has not been built or run by me**; the first GitHub run produces the build log.
* 80 automated logic tests pass in my environment (see `docs/TEST_REPORT.md`). The 35 face tests use **synthetic numbers** and are **not evidence of real face-recognition accuracy**. The face networks have never been run.
* Face recognition has **not** been tested on a Realme C61 or vivo Y03. No accuracy, range, FPS or battery figure exists.
* Anti-spoofing in the face system is a basic motion/geometry check; it **cannot guarantee liveness**.
* **The face model files are NOT in the source ZIP** (see `docs/MODELS.md` for why). The build downloads and verifies them and **fails visibly** if it cannot.

## Get the APK using only your phone
1. In your repo **rukh0694/Ar-Service** (GitHub website, "Desktop site" view helps): **Add file > Upload files**, choose `CARE-Android-Source.zip`, **Commit changes**. (Do not unzip it. Replace the older zip.)
2. Replace `.github/workflows/build-apk.yml` with the new `build-apk.yml` (open the file in GitHub, pencil icon, paste, commit).
3. Open **Actions**. The run **Build CARE APK** starts (or press **Run workflow**). It takes roughly 10-20 minutes.
4. Open the run page. The **summary** shows: APK built or not, whether the face models are inside the APK, and the unit-test result.
   * If the "Face models" step is red, GitHub could not download the models. Re-run, or choose **Run workflow** and tick *allow_missing_face_models* to build a gameplay APK without them (the summary will say so).
5. Download **CARE-debug-apk** (zip containing `CARE-debug.apk`), install it. If the run is red, download **CARE-build-logs** and send me `build.log`.

## First test on two phones
1. Install the same APK on both phones. Open **Device Check** and fix red items.
2. Phone A: **Play > Create match** (host, also a player). Note the 4-letter code. If there is no shared Wi-Fi, turn on A's hotspot and join it from B.
3. Phone B: **Play > Join match**, type the code, **Join**, **I'm ready**. Phone A: **Start match**.
4. Show or wear markers (**Menu > Markers**). Point the camera at the other player's marker and press **FIRE**. Hold the phones in landscape.
   For a desk test set **Marker size** in the host rules to the real width of the marker shown (a phone screen shows roughly 5-7 cm).

Play only in a safe open area, away from roads and traffic.

## What is in the box
| Part | Where |
|---|---|
| Rules engine (host authority) | `game-core/.../HostEngine.kt` |
| Weapons (data-driven) | `app/src/main/assets/weapons.cfg`, `Weapons.kt` |
| Marker tracking maths (landscape-aware) | `Tracking.kt` |
| Network (TCP + UDP discovery) | `game-core/.../net/` |
| Face system (kept, UI hidden) | `game-core/.../face/`, `FaceEngine.kt`, `FaceService.kt`, `FaceSetupScreen.kt` |
| Android app (camera, OpenCV ArUco, overlay, HUD) | `app/` |
| Build | `.github/workflows/build-apk.yml`, Gradle wrapper 8.7 |

## Known limitations
* Not verified: zero lag, 24-player capacity, 200 m range, marker detection range, FPS, thermal behaviour, landscape layout on real screens.
* Hit claims come from the shooter's phone; the host applies bounded rules but cannot physically verify a hit.
* The focal length used for distance is an uncalibrated estimate; the HUD shows an uncertainty and a confidence label.
* Host disconnect ends the match safely (no host migration). Match traffic is not encrypted.
* The app needs the Android `INTERNET` permission only because Android requires it for local network sockets.

## Security
No passwords, keystores or credentials are in this project. The debug APK is signed by Android's automatic debug key.
