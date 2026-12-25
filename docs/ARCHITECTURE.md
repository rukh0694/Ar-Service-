# CARE architecture (Milestone O)

Native Kotlin, single Activity, two Gradle modules. No cloud, account or paid service; matches
run over local Wi-Fi/hotspot. Portrait menus, complete-screen landscape matches at 1.0x zoom,
full HUD editor, MAX graphics profile and genuine 3D weapons are preserved from Milestones K-N.

## Modules
- `game-core` (pure Kotlin/JVM, unit-tested): host rules, weapons, marker tracking maths,
  preview transform, visual appearance matching/tracking (`care.visual`), TCP/UDP networking.
- `app` (Android): screens, CameraX, OpenCV ArUco markers, RTMO-m pose model via ONNX Runtime,
  overlay HUD/skeleton, sensors, diagnostics.

## Visual ID pipeline (marker-free)
1. CameraX analysis frame is converted to an upright BGR image on-device.
2. RTMO-m detects multiple people and COCO-17 keypoints in one pass. The five head points are
   discarded; shoulders/elbows/wrists/hips/knees/ankles are used and head position is derived
   from the shoulders.
3. Chest and leg clothing regions are defined from shoulders/hips/knees/ankles and sampled into
   an appearance descriptor: chest/leg colour histograms, left/right chest pattern, texture and
   body proportions. No single colour decides identity.
4. The descriptor is matched only against consenting participants registered for the current
   match (front/back/left/right/walking views, memory-only on each phone).
5. A multi-person tracker associates detections by predicted IoU, centre motion and appearance,
   coasts through occlusion, and resolves duplicate identities. Identity requires repeated
   votes, a threshold and a margin; otherwise UNKNOWN.
6. Confidence states are HIGH, MEDIUM, LOW, UNKNOWN and LOST. Only HIGH/MEDIUM identified
   players are targetable; the host still validates consent, range, team, cooldown and ammo.

No camera footage, photo or appearance descriptor is sent to the host or other phones.
Registrations are deleted at match end, on leaving, on app close and on consent withdrawal.

## Marker Mode
ArUco marker identification remains available temporarily so Visual ID can be compared against
it on real phones. It is not the primary method for Visual ID matches and must not be removed
until Ajmal approves a separate removal proposal after testing.

## Removed in Milestone O
The previous facial-recognition implementation, its models, enrollment screens, stored templates,
protocol fields and tests were removed completely. Protocol version is now 2, so every phone must
run the same Milestone O build.
