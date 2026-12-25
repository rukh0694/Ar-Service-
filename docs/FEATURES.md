# CARE feature status matrix

Generated from `app/src/main/assets/feature_status.txt` (also shown in the app under **Feature Status**). Status labels follow V4.0 §55 exactly in the app. Milestone B1 (portrait/landscape + camera) is implemented but not verified on a physical device.

"Tests pass" means JVM unit/loopback tests that run without a phone and only for deterministic logic. The first (Marker Mode) APK was built and installed by the project owner; none of the newer work (landscape, wide camera, visual system) has been run on a phone.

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
| Implemented but not verified on a physical device | Display | Portrait outside matches, landscape during matches (B1) | Manifest sensorPortrait; MainActivity switches only for match screen, restores portrait on exit/results. Not seen on a phone yet. |
| Implemented but not verified on a physical device | Display | Complete-screen landscape 1.0x camera (Milestone N) | Standard rear lens, explicit 1.0x zoom, phone-aspect streams, FILL_CENTER full screen, no stretch/minimum crop. Never run on a phone yet. |
| Implemented - NOT verified on a real device | Display | Landscape HUD and controls layout | Written for a wide screen; never seen on a phone. |
| Not implemented | Weapons | Genuine 3D weapon models | Not implemented. No 3D renderer exists yet (the HUD is a 2D canvas). |
| Not implemented | Weapons | Aim down sights (ADS) | Not implemented. |
| Not implemented | Weapons | Real scope (zoomed scope view) | Not implemented. |
| Not implemented | Weapons | Gun sounds | Not implemented. Only simple beeps for fire/hit. |
| Implemented - NOT verified on a real device | Visual ID | RTMO-m multi-person detection + body keypoints | One-stage pose model via ONNX Runtime; head points discarded. Phone accuracy/FPS unmeasured. |
| Implemented - NOT verified on a real device | Visual ID | Clothing/appearance matching + tracking | Chest/leg colour/pattern/texture/proportions, registered participants only, HIGH/MEDIUM/LOW/UNKNOWN/LOST. Logic tests pass; real accuracy unmeasured. |
| Implemented - automated tests pass | Visual ID | Consent, deletion, duplicate rejection | Host requires consent + self-enrollment share in primary mode; numeric profiles memory-only, checksum/expiry/match-bound, deleted on withdrawal/leave/match end. |

