# CARE HANDOFF (Milestone N HUD editor + complete-screen 1x landscape, 24 Dec 2026)

## 1. What CARE is
Offline local-multiplayer physical AR Android combat game. Real environment via rear
camera; players physically move in a safe area; each phone processes its own
camera/identity/HUD/audio; the host phone coordinates match state and is a normal
player with no advantage. Modes: Free For All and Squad (Blue Team vs Red Team only).
No camera video between players. No internet/cloud/accounts needed for matches.

## 2. Authoritative requirements
Ultimate Master Development Manual V4.0 Muse AI Edition controls gameplay/technical
requirements; Ajmal's gameplay screenshot controls HUD appearance; his latest
instructions override conflicts. Portrait outside matches, landscape only in matches.
Visual ID marker-free body/appearance matching (UNKNOWN when unsure, consent
required, no markers/wearables, bystanders never named) + Marker Mode retained
temporarily for comparison. Genuine 3D first-person weapons,
real ADS, live scope, recoil, weapon-specific sounds. Run = hold to sprint, ADS and
firing disabled while sprinting. Grenades start 2, Medical Kits start 3. Removed
systems/controls stay removed. Honest status labels; never claim unmeasured results;
never weaken verification checks; handover ZIP after every milestone.

## 3. Completed milestones
- A Audit/architecture. B1 Portrait/landscape + standard rear 1.0x camera + letterbox.
- C Screenshot-matched HUD/controls. D Identification (superseded by O).
- E OpenGL ES genuine 3D weapons + state animation.
- F ADS alignment, live 3x digital scope, recoil/bloom, synthesized weapon sounds.
- G Host-validated Run/stamina, grenade, medical, snapshot sync.
- H Multiplayer hardening: rate limits, disconnect/reconnect, fairness, capacity sim.
- I Measured adaptive quality (p50/p95/FPS/thermal, levels 0-3).
- J This final package: docs audit, master test plan, known limitations.

## 4. Not yet verified (do not claim)
GitHub APK build green, install/launch, camera, marker accuracy, visual matching accuracy,
HUD/weapon visuals, scope alignment, sounds, grenade/medical feel, Wi-Fi/hotspot,
reconnect, FPS/heat/battery, 24-player capacity — all await Ajmal's phone results
(docs/PHONE_TEST_PLAN_MASTER.md). See docs/KNOWN_LIMITATIONS.md.

## 5. Key files
Orientation: AndroidManifest.xml, MainActivity.kt. Camera: CameraCaps.kt,
CameraController.kt, PreviewTransform.kt. HUD: GameScreen.kt, ArOverlayView.kt.
3D weapons: WeaponView.kt, game-core WeaponModels.kt. Audio: WeaponAudio.kt,
assets/sounds/, tools/generate_sounds.py. Visual ID: VisualPoseEngine.kt, VisualService.kt,
VisualSetupScreen.kt, game-core care/visual/. Combat/host: HostEngine.kt,
Models.kt, Weapons.kt. Networking: game-core net/Links.kt, MatchSession.kt.
Performance: Diagnostics.kt, game-core Perf.kt. Docs: docs/.

## 6. Tests
99 non-network unit tests pass locally (see VERIFICATION_LOGS.txt). Loopback network
tests are excluded locally due to sandbox socket interception and must run in CI.
Static workflow checks pass locally. No physical-device results exist yet.

## 7. How to build (phone-only, Ajmal's path)
1. Replace `.github/workflows/build-apk.yml` in the repo with the supplied workflow
   (uploading a ZIP does NOT replace it).
2. Delete older CARE ZIPs from repo root; upload only `CARE-Android-Source-M.zip`.
3. Actions > Build CARE APK > Run. Step must say "Milestone M maximum graphics";
   model fetch must succeed (RTMO model not in the ZIP).
4. Download APK artifact, install on Realme C61 + vivo Y03.
Local build: JDK 17 + Android SDK 34, `./gradlew :game-core:test :app:assembleDebug`.

## 8. Next work after phone results
Fix failures by exact step/screenshot; calibrate visual thresholds; tune adaptive
quality per phone from diagnostics; adjust combat rule values per Ajmal; consider
stronger appearance model if descriptor is weak; gradual capacity
testing 2 -> 4 -> more phones toward the 24 target.


## Milestone K update (23 Dec 2026)
Ajmal asked for very high graphics/resolution like Light Wars: AR. K adds original
high-detail visuals only (no copied assets): High default, selectable Ultra, separate
preview/analysis resolution, detailed weapons/hands/materials/lighting/effects/MSAA,
and glass HUD/menu polish. Gameplay rules are unchanged. Test with
docs/PHONE_TEST_PLAN_K.md on Realme C61 and vivo Y03 before claiming visual/FPS success.

## Milestone L update (23 Dec 2026)
Ajmal asked for all gun animations, different gun sounds, recoil and graphics at
Light Wars: AR level. L adds original articulated animation, per-weapon recoil
springs, phased reloads, draw/inspect/ADS/sprint/utility animation, sights/lasers,
richer effects/damage numbers and layered distinct sounds for every weapon/action.
No commercial assets copied. Test with docs/PHONE_TEST_PLAN_L.md.

## Milestone M update (23 Dec 2026)
Ajmal directed maximum graphics like a roughly 400 MB game and said lag/device
limits are not the priority. M makes MAX the default profile, removes adaptive
graphics/analysis downgrade in MAX, adds original generated 4K PBR-style
textures, expands weapons to 317-341 3D parts each, and upgrades lighting/effects.
The generated PNGs are not in the small source ZIP; the workflow runs
tools/generate_graphics_assets.py before building so the APK contains them.
Test with docs/PHONE_TEST_PLAN_M.md. Phone verification is still pending.

## Milestone N update (24 Dec 2026)
Ajmal asked for a full HUD editor and landscape on the complete phone screen,
not a small square/rectangle, without very zoomed or very far camera view.
N adds Settings → Open full HUD editor (landscape editor, portrait Settings on
Done/Back): drag Pause/Settings/FIRE/RUN/ADS/SCOPE/RELOAD/GRENADE/MEDICAL/
SWITCH anywhere, per-button size 60-160%, opacity 25-100%, auto-save, reset.
Match camera fills the complete landscape phone at exactly 1.0x zoom:
phone-aspect preview/analysis targets, FILL_CENTER, no black bars, no stretch,
minimum edge crop, hidden system bars, shared PreviewTransform for overlay.
Version 2.4.0-n (versionCode 18). Local core/app compile passed, 102/102
non-network tests passed, static checks passed. GitHub build and phone
verification are still required; test with docs/PHONE_TEST_PLAN_N.md.

## Milestone O update (25 Dec 2026)
Ajmal directed complete removal of facial recognition and replacement with a
Light Wars AR-style marker-free system based on its publicly documented mechanism
(body points + chest/leg clothing colours, on-device, no facial geometry).
Implemented: RTMO-m multi-person pose detection/keypoints via ONNX Runtime
(head points discarded), chest/leg appearance descriptors, current-match visual
registration (front/back/left/right/walking), multi-person tracking with
crossing/occlusion/duplicate handling, HIGH/MEDIUM/LOW/UNKNOWN/LOST states.
Marker Mode retained temporarily for comparison; do not remove it without
Ajmal's approval after testing. Protocol version 2. Version 2.5.0-o.
Key files: VisualPoseEngine.kt, VisualService.kt, VisualSetupScreen.kt,
game-core care/visual/VisualId.kt, docs/MODELS.md, docs/PHONE_TEST_PLAN_O.md.
Phone verification pending: install/launch, registration, front/back/side
matching, similar clothing, crossing, occlusion, FPS/RAM/heat on C61/Y03.

## Milestone P update (25 Dec 2026) - current
Light Wars AR-style complete experience overhaul with original CARE assets/names/layout only:
home (level/XP/coins), FFA/Teams squad creation, nearby join + code, squad room, 12-blaster
Armory, 6-slot Gunsmith, AIM/FIRE HUD, optic SCOPE zoom, Even Footing armory rules,
host-validated grenade/flash/smoke gear with throw arc/whiteout/smoke cloud, podium+rewards.
Size optimization: 2048 WebP textures, arm64-only (C61/Y03 arm64; 32-bit dropped).
Protocol 3, version 2.6.0-p versionCode 20. Visual ID + temporary Marker Mode preserved.
Phone verification pending; test docs/PHONE_TEST_PLAN_P.md.

## Milestone Q update (25 Dec 2026) - current
Solo Mode added (original skybots/names): Home/Play SOLO, portrait setup/safety/difficulty, landscape complete-screen 1x skybot waves, boss every 5 waves, powerups, rewards, RTMO person-block. Version 2.7.0-q versionCode 21, protocol unchanged 3. FFA/Teams/Visual ID/Marker temporary/HUD editor preserved. Phone verification pending; docs/PHONE_TEST_PLAN_Q.md.

## Milestone R update (25 Dec 2026)
Gun overhaul: distinct variants for all 12 blasters, visible attachments + presentation stat effects, per-blaster recoil/sway/turn-lag/scope-sway/low-ammo animation, Arctic/Neon/Gilded skins. Version 2.8.0-r versionCode 22, protocol unchanged 3. Solo/FFA/Teams/Visual ID/Marker temporary/HUD editor preserved. Phone verification pending; docs/PHONE_TEST_PLAN_R.md.

## Milestone S update (25 Dec 2026) - current
Extraordinary Self-Enrollment primary Visual ID: own-body capture front/back/left/right/walking with auto-capture, consent, numeric-only checksum/expiry/match-bound profile package, host validation/distribution over local Wi-Fi, joiner sync, start blocked until all live players shared, withdraw/delete propagation, memory-only purge match end/leave. Manual fallback + temporary Marker preserved. Version 2.9.0-s versionCode 23, protocol 4. Internet cloud relay needs future CARE server/account; package format is relay-ready, no third-party relay. Phone verification pending; docs/PHONE_TEST_PLAN_S.md.
