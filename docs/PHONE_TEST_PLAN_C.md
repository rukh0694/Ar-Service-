# CARE Milestone C phone test plan (includes B1 checks)

Build first: replace .github/workflows/build-apk.yml with the new workflow, delete older CARE ZIPs from repo root, upload CARE-Android-Source-C.zip only, run Actions > Build CARE APK. The static-check step must say "Milestone C HUD". Download the APK artifact and install on Realme C61 and vivo Y03.

B1 checks (still required): portrait menus; Device Check camera rows screenshot; landscape only in match (both sides); camera matches stock 1x, not stretched; marker bracket alignment centre/edges; exit returns portrait, camera off; Results portrait.

C checks:
- C-1 Top panels: Blue score | Match code + timer counting down | Red score. Scores change after an elimination.
- C-2 Pause (top-left) opens menu; Resume works; Settings (top-right) toggles vibration/audio/diagnostics.
- C-3 Roster (right) lists Blue/Red players, marks (You), updates when someone joins/leaves/is eliminated. Nothing important hidden behind it.
- C-4 Kill feed (upper-left) shows hits/eliminations; score toast appears bottom-left after an elimination.
- C-5 Player name + HP plate above corner brackets; HP changes after hits.
- C-6 Bottom-left HP bar and ammo/weapon panel are correct; tapping the ammo panel switches weapon; Reload button reloads; empty magazine shows TAP RELOAD.
- C-7 FIRE button shoots (hold for auto weapons). ADS hold shows ADS state and tighter crosshair.
- C-8 Hold RUN: SPRINTING shows and FIRE/ADS do not work; release RUN and they work again.
- C-9 SCOPE (sniper only), GRENADE 2 and MEDICAL 3 buttons are visible in position and honestly say they arrive in Milestones F/G. They must not fake an effect.
- C-10 No removed controls anywhere. No 2D gun image. Layout fits both landscape directions without overlap blocking controls; note any overlap with a screenshot.

Report per phone: model / Android / B1 pass-fail / C-1..C-10 pass-fail / Device Check screenshot / HUD screenshot / notes.
