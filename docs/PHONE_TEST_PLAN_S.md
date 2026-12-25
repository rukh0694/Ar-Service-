# CARE Milestone S phone test plan (2.9.0-s)

## What changed
Extraordinary Self-Enrollment is now the primary Visual ID flow. Each player registers only
their own body on their own phone (front/back/left/right/walking, auto-capture when stable),
consents, and shares a numeric descriptor package through the host to match players over the
same Wi-Fi/hotspot. No photo/video/face data. Manual registration is fallback only when the
host switches Enrollment to Manual; Marker Mode remains temporary comparison.

Honest limitation: true internet cloud relay is not included because CARE has no server/account
yet and descriptors must not be sent to random third-party relays. The package format is
internet-ready for a future authenticated CARE relay.

## Test
1. Install same 2.9.0-s APK on both phones. Uninstall old CARE first if signature conflict.
2. Host creates FFA or Teams with Visual ID + Self-Enroll + Share (primary).
3. Second phone joins by nearby/code. Both open SELF-ENROLL / SHARE PROFILE.
4. Each player consents, props phone up or asks someone to hold it, captures own
   front/back/left/right/walking views. Check auto-capture and view count.
5. Each taps SHARE MY PROFILE TO SQUAD. Lobby must show self-enroll shared for both,
   and setup must show imported here for the other player.
6. Try START before one player shares: host must block with self-enrollment message.
7. After both shared, start match. Check correct name front/back/side at 2m/4m/6m,
   UNKNOWN for non-player/similar clothing, no wrong name.
8. Withdraw/delete profile in lobby on one phone: other phone status must clear and
   that player must not be named/targetable until re-enrolled/shared.
9. Host switches Enrollment to Manual fallback: manual register buttons appear.
10. Switch Marker codes: profiles purge; marker comparison still works.
11. Solo still opens/starts; gun ADS/recoil/reload still work; HUD editor still works.
12. Report screenshots/video, registration difficulty, wrong names, lag/heat/RAM/crash.
