# Requirements traceability (V4.0)

Status labels are exactly V4.0 §55: Implemented and verified / Implemented but not verified on a physical device / Partially implemented / Simulated / Not implemented.
Full §§1-61 audit table is in the Milestone A audit document delivered with the handover package; this file tracks changes from B1 onward.

| § | Requirement | Location | Status after B1 | Next verification |
|---|---|---|---|---|
| 5 | Portrait outside match, landscape in match | AndroidManifest, MainActivity | Implemented but not verified on a physical device | Phone test B1-1..B1-4 |
| 6 | Standard rear 1x camera, natural FOV, no stretch/crop | CameraCaps, CameraController | Implemented but not verified on a physical device | Device Check + FOV comparison B1-5..B1-7 |
| 7 | One coordinate system preview/overlay/crosshair | PreviewTransform, ArOverlayView | Implemented but not verified on a physical device | Marker alignment at edges B1-8 |
| 8-12 | Marker + Face Identity + Re-ID + tracking, same HUD | Existing marker/face code; Re-ID absent | Partially implemented | Milestone D |
| 13-16 | Screenshot HUD, Run, no removed controls | GameScreen, ArOverlayView (Milestone C) | Implemented but not verified on a physical device | Phone test C-1..C-10; Run host validation in G |
| 17-24 | 3D weapons, ADS, scope, recoil, feedback | None yet | Not implemented | Milestones E-F |
| 25-27 | Weapon sounds, grenade (start 2), medical kit (start 3) | Beeps only | Not implemented | Milestones F-G |
| 28-33 | Match state, host validation, offline multiplayer, 24 target | HostEngine, net | Implemented but not verified on a physical device | Milestone H |
| 34-35 | Realme C61/vivo Y03 optimisation | Profiles, diagnostics | Partially implemented | Milestone I measurements |
| 36-39 | Safety, privacy, permissions, architecture | Safety screen, manifest, ARCHITECTURE.md | Partially implemented | Review each milestone |
| 56-58 | Documentation + handover ZIP | docs/, HANDOFF.md | Partially implemented | Updated every milestone |
