# CARE - Offline AR Multiplayer Game (Android)

Offline augmented-reality multiplayer game. The live camera is the battlefield, weapons are
virtual 3D, and phones talk over local Wi-Fi or hotspot. No internet, account or cloud is used
during a match.

## Current milestone: O (v2.5.0-o)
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
both players consent in **Visual ID Setup**, register each other's front/back/left/right/walking
views, then start. See `docs/PHONE_TEST_PLAN_O.md`.

Play only in a safe open area, away from roads and traffic.
