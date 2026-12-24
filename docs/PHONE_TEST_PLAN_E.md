# CARE Milestone E phone test plan (includes B1+C+D checks)

Build: replace .github/workflows/build-apk.yml, delete older CARE ZIPs, upload CARE-Android-Source-E.zip only, run Build CARE APK. Step must say "Milestone E 3D weapons". Install on Realme C61 + vivo Y03. Run B1/C/D plans first.

E checks:
- E-1 In a match, a 3D rifle is visible lower-right over the live camera. It has depth (receiver, handguard, magazine, stock, sights), not a flat picture. Screenshot it.
- E-2 Weapon does not block the crosshair, FIRE/RUN/ADS buttons, roster or ammo panel. Note any overlap.
- E-3 Fire: weapon kicks back/up and recovers. Hold fire on rifle: repeated recoil. Camera preview itself must not shake.
- E-4 Reload: weapon dips/tilts during reload and returns when ammo refills.
- E-5 Tap ammo panel to switch: weapon lowers, pistol appears (smaller, slide/grip), switch back to primary.
- E-6 Choose sniper in loadout: long barrel + scope tube visible. Shotgun: pump + magazine tube visible. Screenshot each.
- E-7 Hold ADS: weapon moves to centre, sight near crosshair. Release: returns lower-right. (Live scope magnification is Milestone F.)
- E-8 Hold RUN: weapon lowers/tilts and bobs; FIRE/ADS disabled; release restores.
- E-9 Rotate to opposite landscape side: weapon stays correct, no stretching, no black box around it.
- E-10 Performance: smoothness, heat, battery over 10 minutes on each phone. Any flicker, missing weapon, or crash: record exact step.

Report per phone: model / Android / B1+C+D pass-fail / E-1..E-10 pass-fail / screenshots of each weapon / notes.
