# CARE known limitations (Milestone M, 23 Dec 2026)

Honest status: implemented and unit-tested, NOT yet verified on physical phones.
GitHub APK build has not been confirmed green by Ajmal yet.

1. Visual ID thresholds are uncalibrated. Detection/matching accuracy, range,
   false-identity rate, FPS, RAM, battery and heat on Realme C61/vivo Y03 are unmeasured.
   Similar clothing will produce UNKNOWN by design.
2. Person detection uses OpenCV HOG (older detector): best on upright full bodies;
   partial/occluded people may be missed. A learned detector/Re-ID model is the
   proposed upgrade if phone results are weak.
3. Scope is 3x digital magnification: softer than optical zoom, no new detail.
4. Milestone M weapons are maximum-detail original 3D models with generated 4K
   textures and stylised gloved hands/sleeves, not photorealistic scanned
   commercial models. MAX resolution is limited by each phone camera/screen;
   visual quality, FPS, heat and battery still need phone testing. MAX has no
   adaptive downgrade, so lag/heat are expected on weaker phones.
5. Grenade has no splash damage (host has no player positions; not faked).
6. Combat rule values beyond Ajmal's starting counts (grenade 70 dmg/25 m/1.2 s fuse,
   medical +50/3 s, stamina) are defaults awaiting his adjustment.
7. 24 players, 30 FPS, Wi-Fi/hotspot reliability and thermal behaviour are targets
   with simulation/instrumentation only; not physically proven.
8. Host cannot physically verify hits (no camera video between players by design);
   anti-cheat is bounded host validation, not proof.
9. The RTMO-m visual model is fetched at build time, not in the
   source ZIP; the workflow fails visibly if they cannot be obtained.
10. Additional portrait-screen screenshots from Ajmal are still outstanding; portrait
    layout follows the manual until he supplies them.
