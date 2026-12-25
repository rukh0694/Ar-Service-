# Requirements traceability (current state)

Status words match `FEATURES.md`.

| Requirement | Implemented in | Status |
|---|---|---|
| FFA and Squad, asymmetric teams, host is a normal player | `HostEngine`, lobby screens | Logic tests pass |
| Offline local wireless play | `net/Links.kt`, `net/Discovery.kt`, `MatchSession` | Loopback tests pass; real Wi-Fi was verified by the first APK only in part (owner report) |
| Marker-based identity (default) | `MarkerDetector`, `Tracking.kt`, marker assets | Maths tested; first APK worked on a phone |
| Portrait outside match / landscape in match (B1) | Manifest `sensorPortrait`, `MainActivity.applyPortrait/applyMatchLandscape` | Implemented but not verified on a physical device |
| Standard rear 1.0x camera, natural FOV (B1) | `CameraCaps`, `CameraController`, `PreviewTransform` | Implemented but not verified on a physical device |
| Weapons data-driven with falloff | `Weapons.kt`, `weapons.cfg` | Logic tests pass |
| Host-validated combat | `HostEngine.handleFire` | Logic tests pass |
| Genuine 3D weapons, ADS, real scope, gun sounds | - | Not implemented |
| Removed vehicle system | - | Removed (code, controls, permissions, tests, docs) |
