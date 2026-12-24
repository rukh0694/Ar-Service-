# CARE feature status matrix

Generated from `app/src/main/assets/feature_status.txt` (also shown in the app under **Feature Status**). Status labels follow V4.0 §55 exactly in the app. Milestone B1 (portrait/landscape + camera) is implemented but not verified on a physical device.

"Tests pass" means JVM unit/loopback tests that run without a phone and only for deterministic logic. The first (Marker Mode) APK was built and installed by the project owner; none of the newer work (landscape, wide camera, face system) has been run on a phone.

| Status | Area | Feature | Note |
|---|---|---|---|
| Implemented - automated tests pass | Game | Free For All and Squad modes, 2-4 teams, asymmetric team sizes | Host assigns players to teams in the lobby; 1v3, 5v1, 12v12 style splits work. |
| Implemented - automated tests pass | Game | Weapons are data-driven with distance damage falloff | assets/weapons.cfg; values are fictional game balance. |
| Implemented - automated tests pass | Game | Combat lifecycle with automatic host validation | Ammo, cooldown, range, team, sequence, age and duplicate checks. No manual approval. |
| Implemented - automated tests pass | Game | Health, shield rule, one-time elimination, assists, scores, respawn, match end | Time limit, score limit, last-standing rules. |
| Implemented - automated tests pass | Game | Host plays as a normal player (either team, can be eliminated) | Same validation path as remote players. |
| Implemented - automated tests pass | Network | Compact versioned text protocol over TCP, bounded line size | Garbage and oversized input are ignored (test). |
| Implemented - automated tests pass | Network | Host + 2 clients converge over real sockets (loopback) | Damage, elimination, score, duplicate suppression, host-left handling. |
| Implemented - NOT verified on a real device | Network | Real Wi-Fi / hotspot play between phones | Loopback only was tested. Some Wi-Fi routers block device-to-device traffic (AP isolation). |
| Implemented - NOT verified on a real device | Network | UDP broadcast match discovery | Loopback tested. Manual host IP entry is the fallback. |
| Implemented - automated tests pass | Network | Auto-reconnect and slot re-attach within 60 s | Engine re-attach tested; real-network reconnect not verified. |
| Not implemented | Network | UDP transport for frequent state | Not needed: positions are never streamed. TCP only (deliberate). |
| Not implemented | Network | Host migration | Host leaving ends the match safely (as allowed by the spec for release 1). |
| Implemented - NOT verified on a real device | Network | 24-player capacity | Engine and snapshot size verified for 24 players. Real-network load test NOT done. |
| Implemented - NOT verified on a real device | Network | 200 m phone-only range | Not verified. Depends on phones, walls and interference. |
| Implemented - automated tests pass | Vision | 24 ArUco markers (DICT_4X4_50) generated and decoded | Decoded 24/24 with OpenCV on synthetic images. |
| Implemented - NOT verified on a real device | Vision | CameraX + OpenCV marker detection on a phone | Code written; never run on a phone. |
| Implemented - automated tests pass | Vision | Distance estimate with uncertainty, smoothing, jump rejection | Math tested. Accuracy on real phones NOT measured; focal length is an uncalibrated estimate. |
| Implemented - automated tests pass | Vision | High/Medium/Low/Lost confidence, stale-track expiry, duplicate IDs ignored | Thresholds are unmeasured defaults. |
| Implemented - automated tests pass | Vision | Gyro-assisted label prediction | Projection math tested. Real sensor behaviour not verified. |
| Implemented - NOT verified on a real device | Vision | Detection range per phone | Must be measured on Realme C61 and vivo Y03. |
| Implemented - NOT verified on a real device | UI | Camera permission flow, live preview, camera released on exit | Written to the CameraX lifecycle; not run on a phone. |
| Implemented - NOT verified on a real device | Perf | 30 FPS target on low-end phones | Engineering goal, not measured. Performance guard halves analysis under load. |
| Partial | Engine | Custom AR engine | Camera + sensors + marker tracking + gyro prediction + anchors-by-direction only. |
| Not implemented | Engine | Visual-inertial odometry and SLAM | Major engineering project, not implemented. |
| Not implemented | Engine | Plane/depth/light estimation and hit testing | Not implemented. |
| Not implemented | Engine | OpenGL ES renderer | Canvas overlay used instead (deliberate). No 3D models. |
| Not implemented | Engine | Custom C++/NDK code | OpenCV's own native library is used via Java. No custom C++. |
| Implemented - automated tests pass | UI | Graphics profiles never change game rules | Milestone K profiles change preview resolution, analysis size, MSAA and effects only. |
| Implemented - NOT verified on a real device | UI | Diagnostics: FPS, temperature, tracking, network, support report | Written; not run on a phone. |
| Implemented - NOT verified on a real device | UI | Full HUD editor + settings (Milestone N) | Landscape editor drags every match button; per-button size/opacity; auto-save/reset. Written; not run on a phone. |
| Partial | Network | Anti-cheat | Bounded rules only. The host cannot see camera feeds, so hits cannot be physically verified. |
| Partial | Face | Identification mode choice (Marker default, Face optional) | Rules and host logic exist and are logic-tested, but the user-facing toggle, consent and enrollment screens are HIDDEN (Features.FACE_UI=false) until the project is ready for them. Matches use Marker identification. |
| Partial | Face | Explicit per-player consent, required to start, withdrawable | Host-side rules are logic-tested. The screens that would ask for consent are hidden for now. |
| Implemented - NOT verified on a real device | Face | Embedding similarity matching with thresholds (never guesses) | Decision logic (unknown / below-threshold / ambiguous / duplicate) passes LOGIC tests on synthetic numbers. That is NOT evidence of real recognition accuracy. |
| Implemented - NOT verified on a real device | Face | Identity tracking with votes: HIGH / MEDIUM / LOW / UNKNOWN / LOST | Voting and duplicate-rejection logic passes logic tests on synthetic numbers; real behaviour unmeasured. |
| Partial | Face | Guided enrollment logic and camera screen | Logic is tested on synthetic data. The enrollment screens are hidden (postponed); never run on a phone. |
| Implemented - automated tests pass | Face | Deletion rules and retention policy (logic) | Withdraw consent, delete one/all, leave match, match end, stale purge at startup. Deterministic logic, no models needed. |
| Implemented - automated tests pass | Face | Recognised face maps to the same player ID used by markers | Same targeting and host-validated hit path (deterministic logic). |
| Implemented - NOT verified on a real device | Face | Face detection (YuNet) and embedding (SFace/MobileFaceNet) on a phone | Code compiled against the OpenCV 4.9.0 Java API. The models were never executed here. Accuracy and range are NOT measured. |
| Implemented - NOT verified on a real device | Face | Camera frame conversion, enrollment camera screen, in-game face labels | Written; never run on a phone. |
| Implemented - NOT verified on a real device | Face | Keystore AES-GCM encrypted template storage | Written; never run on a phone. Falls back to memory-only, never plaintext. |
| Implemented - NOT verified on a real device | Face | Face recognition range, accuracy, FPS and battery use | NOT measured. Do not assume any figure. |
| Partial | Face | Anti-spoofing | Basic motion/geometry check plus head-turn enrollment. It cannot guarantee liveness and can be fooled (e.g. a video). |
| Partial | Face | Distance in Face Identity Mode | Rough face-size estimate (assumes 15 cm face width, +/-30%), uncalibrated. Hits are capped by a host-set face range; no precise falloff claims. |
| Not implemented | Face | MobileFaceNet as TFLite | SFace (a MobileFaceNet model) as ONNX through OpenCV is used instead: no new dependency, licensed, documented in docs/MODELS.md. |
| Not implemented | Face | Per-person distance calibration | Not implemented. |
| Implemented but not verified on a physical device | Display | Portrait outside matches, landscape during matches (B1) | Manifest sensorPortrait; MainActivity switches only for match screen, restores portrait on exit/results. Not seen on a phone yet. |
| Implemented but not verified on a physical device | Display | Complete-screen landscape 1.0x camera (Milestone N) | Standard rear lens, explicit 1.0x zoom, phone-aspect streams, FILL_CENTER full screen, no stretch/minimum crop. Never run on a phone yet. |
| Implemented - NOT verified on a real device | Display | Landscape HUD and controls layout | Written for a wide screen; never seen on a phone. |
| Not implemented | Weapons | Genuine 3D weapon models | Not implemented. No 3D renderer exists yet (the HUD is a 2D canvas). |
| Not implemented | Weapons | Aim down sights (ADS) | Not implemented. |
| Not implemented | Weapons | Real scope (zoomed scope view) | Not implemented. |
| Not implemented | Weapons | Gun sounds | Not implemented. Only simple beeps for fire/hit. |
