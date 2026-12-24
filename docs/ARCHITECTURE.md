# CARE architecture (Milestone B1)

Native Kotlin, single Activity, two Gradle modules. No cloud, account or paid service; matches run over local Wi-Fi/hotspot.

## Modules
- `game-core` (pure Kotlin/JVM, unit-tested): match rules/host engine, weapons, marker tracking maths, preview transform, face decision logic, TCP/UDP networking.
- `app` (Android): screens, CameraX camera, OpenCV ArUco/YuNet/SFace, overlay HUD, sensors, diagnostics.

## Orientation (V4.0 §5)
Manifest declares `sensorPortrait`. `MainActivity.applyPortrait()` is used for every non-match screen; `applyMatchLandscape()` (sensor-landscape, both directions) is called only when the match screen opens in `startGame()`. Exit/results restore portrait. `configChanges` includes orientation/screenSize/smallestScreenSize/screenLayout so the Activity, session and match state survive rotation. Root views receive system-bar/cutout insets; match uses short-edges cutout mode.

## Camera (V4.0 §§6-7)
`CameraCaps` enumerates every Camera2 camera (facing, logical/physical IDs, focal lengths, sensor size, orientation, zoom range, hardware level, preview/analysis sizes, FPS ranges) and ranks back cameras: logical first, then horizontal FOV closest to a normal main lens (~72°). `CameraController` binds that camera through CameraX and explicitly sets zoom ratio 1.0. In matches (Milestone N) preview/analysis targets are shaped to the complete landscape phone aspect ratio as closely as the camera allows and PreviewView is FILL_CENTER: full phone screen, no black bars, no stretch, minimum edge crop. Portrait enrollment keeps sensor-aspect targets. `PreviewTransform` (game-core, unit-tested) is the single mapping used by brackets/labels/crosshair. Analysis uses KEEP_ONLY_LATEST (bounded queue). No camera video leaves the phone.

Known B1 limitation: preview still uses PreviewView; moving the camera into a GL texture for genuine 3D weapons/live scope is Milestone E/F work. Actual selected camera, sizes and FOV must be verified in Device Check on Realme C61 and vivo Y03.

## Identity, combat, networking (unchanged in B1)
Marker Mode (ArUco DICT_4X4_50) is the dependable path. Face Identity code (YuNet+SFace, consent, encrypted templates, UNKNOWN) exists but its UI remains hidden until Milestone D; Person Re-ID is not implemented yet. Host validates combat events; host is a normal player. See FEATURES.md for exact §55 status labels.

## Decisions recorded 21 Dec 2026
Run = hold to sprint, ADS/firing disabled while sprinting (Milestone G). Grenades start at 2, Medical Kits at 3 (Milestone G). Squad = Blue vs Red only. Face Identity uses no physical markers/QR/stickers/wearables. ADS/Scope/Reload/Switch placement: proposal in HUD_LAYOUT_PROPOSAL.md, not finalised.
