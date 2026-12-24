# CARE master phone test plan (Milestone J final package)

One build contains B1+C+D+E+F+G+H+I+J. Test in order; stop and report the first failure with a screenshot.

## Build (GitHub, on your phone)
1. In your repo open `.github/workflows/build-apk.yml`, delete ALL text, paste the new workflow file, commit.
2. Delete every older CARE ZIP from the repo root. Upload ONLY `CARE-Android-Source-J.zip`. Commit.
3. Actions > Build CARE APK > Run workflow.
4. Confirm the step says "Static project checks (Milestone J final...)" and "Fetch face models" succeeds.
5. Download the APK artifact and install on Realme C61 and vivo Y03. Allow camera permission.

## Session 1 — basics (each phone)
- Portrait menus; rotate phone, menus stay portrait.
- Device Check: screenshot camera rows.
- Create room (host) / join (client) on same Wi-Fi. Lobby portrait.
- Start match: landscape only now. Camera looks like stock 1x, not zoomed/stretched.
- HUD matches screenshot; 3D rifle visible lower-right. Screenshot.
- Fire/reload/switch/ADS/Run work; exit match returns to portrait.

## Session 2 — combat (2 phones, Marker Mode)
- Marker brackets track opponent; hits/elimination/respawn/score agree on both screens.
- Grenade (2), medical (3), sprint stamina behave as in PHONE_TEST_PLAN_G.
- Sniper scope 3x live view; sounds distinct per weapon.

## Session 3 — Face Identity (2 phones, consenting players only)
- Enroll face + body views; front/back/side identification; non-enrolled person = UNKNOWN.
- Report ANY wrong name exactly (who, distance, lighting, clothing).

## Session 4 — network + performance
- Hotspot join (data off). Wi-Fi off/on mid-match reconnect.
- Diagnostics overlay ON: 5-min matches, screenshots of fps/p95/quality per phone; battery/heat notes.

## Report format
Phone / Android / session pass-fail / screenshots / exact failure step / numbers.
Nothing is claimed verified until these results exist.
