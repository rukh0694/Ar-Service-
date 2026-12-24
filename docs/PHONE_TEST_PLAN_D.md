# CARE Milestone D phone test plan (includes B1+C checks)

Build: replace .github/workflows/build-apk.yml, delete older CARE ZIPs from repo root, upload CARE-Android-Source-D.zip only, run Build CARE APK. Static-check step must say "Milestone D identification". The "Fetch face models" step must succeed. Install on Realme C61 + vivo Y03.

First run B1+C checks (docs/PHONE_TEST_PLAN_C.md), including Marker Mode regression: marker match still detects, brackets align, fire/reload/swap and sync work.

D checks (2 phones minimum, good light, safe area):
- D-1 Create match, set identification to Face Identity in rules. Lobby shows Face Identity Setup.
- D-2 Each player gives consent on their own phone. Without consent, enrollment must be refused.
- D-3 Enroll the other player's face (guided samples) and Body views (front/back/left/right/walking). Record quality score and which body views saved. Note if person detection fails to find the player.
- D-4 Start match. Facing each other: name + HP plate appears with HIGH/MEDIUM and FACE source. Crosshair turns red on opponent; fire registers hit.
- D-5 Opponent turns BACK to camera: identity should recover from body Re-ID/tracking (BODY/TRACK source) or show UNKNOWN. It must never show the wrong name. Record time to recover and distance.
- D-6 Side view and walking across: same check. Record distances where identification works/fails (approx metres).
- D-7 A non-enrolled person walks through: must show UNKNOWN and must not be hittable.
- D-8 Similar clothing test if possible: two people in similar colours. Wrong-name results must be reported exactly.
- D-9 Withdraw consent during match: templates deleted, that player becomes UNKNOWN on the other phone.
- D-10 Delete enrollment / Delete ALL works. Match end deletes templates.
- D-11 Performance: lag, heat, battery drain over 10 minutes, camera smoothness, on each phone separately.
- D-12 Marker Mode still works after Face Identity testing (regression).

Report per phone: model / Android / B1+C pass-fail / D-1..D-12 pass-fail / enrollment quality / identification distances / wrong-name events (critical) / notes + screenshots.
