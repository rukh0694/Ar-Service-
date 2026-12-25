# CARE - Offline AR Multiplayer Game (Android)

Offline augmented-reality multiplayer game. The live camera is the battlefield, weapons are
virtual 3D, and phones talk over local Wi-Fi or hotspot. No internet, account or cloud is used
during a match.

## Current milestone: Q (v2.7.0-q)
- **Solo Mode:** Home/Play SOLO entry, portrait setup with safety warning and difficulty,
  landscape complete-screen 1x camera skybot waves (Scout/Weaver/Striker/Bulwark, Aegis Prime
  boss every 5 waves, 10 waves to victory), orientation-anchored original 3D-look skybots,
  player HP/shield, AIM/FIRE/SCOPE/auto-reload/gear/medical/switch, hit markers, damage
  numbers, tracers, recoil, score/XP/C-Coins, Patch/Shield/Rapid/Overcharge powerups,
  pause/game-over/victory results. On-device RTMO person detection pauses firing in Solo
  (no facial recognition). Protocol unchanged (3); multiplayer unaffected.
- Phone verification pending. See docs/PHONE_TEST_PLAN_Q.md.

## Previous milestone: P (v2.6.0-p)
- Light Wars AR-style experience overhaul with ORIGINAL CARE assets/names/layout: home screen
  with level/XP/coins, Free For All / Teams squad creation, nearby squad join + 4-letter code,
  squad room, 12-blaster Armory, 6-slot Gunsmith, AIM/FIRE HUD, optic zoom, gear cycle
  (grenade/flashbang/smoke with host validation), throw arc, flash whiteout, smoke cloud,
  podium + XP/coin rewards.
- Size optimization: 2048px WebP textures (MAX GPU texture size unchanged), arm64-only native
  libraries (Realme C61/vivo Y03 are arm64; 32-bit-only phones no longer supported).
- Protocol version 4: every phone must run this same build. Visual ID and temporary Marker
  Mode, HUD editor, complete-screen 1x landscape and host validation are preserved.
- Phone verification pending. See docs/PHONE_TEST_PLAN_P.md.

## Previous milestone: O (v2.5.0-o)
- **Visual ID (marker-free):** RTMO-m multi-person human detection and body keypoints, chest/leg
  clothing appearance analysis, continuous tracking and matching against participants registered
  for the current match. Front, back and side views are supported by design; real-phone accuracy
  is not yet measured.
- **No facial recognition:** the old implementation, models, enrollment and stored templates were
  removed completely.
- **Marker Mode retained temporarily** for comparison until Ajmal approves its removal.
- Portrait menus, complete-screen landscape matches at 1.0x zoom, full HUD editor, MAX graphics,
  animated 3D weapons, ADS/scope, Run, grenades and medical kits are preserved.
- Free For All and Squad (Blue vs Red), host-validated combat, reconnect and diagnostics remain.

## Build
GitHub Actions (`Build CARE APK`) fetches the RTMO-m model, generates graphics/marker/sound
assets, builds the debug APK and runs unit tests. Download the `CARE-debug-apk` artifact from the
run page, unzip it and install `CARE-debug.apk`. Every phone must use the same build.

## Visual ID test
Create a match, set Identification to **Visual ID (marker-free)**, join from the second phone,
both players consent in **Self-Enroll Visual ID**, register only their own front/back/left/right/walking views and share profiles to the squad
views, then start. See `docs/PHONE_TEST_PLAN_O.md`.

Play only in a safe open area, away from roads and traffic.
