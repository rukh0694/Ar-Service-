# Real-device verification plan

**Milestone B1:** use `PHONE_TEST_PLAN_B1.md` first (portrait/landscape, camera selection/FOV, alignment). Older checks below remain for later milestones.


## Landscape and wide camera (new in v1.2; not yet seen on a phone)
L1. Start a match: the game must be landscape, and must also work when you flip the phone to the opposite landscape side.
L2. Compare the live view with the phone's normal camera app in video mode: is the field of view similar (wide), or visibly cropped? Note the phone and the profile.
L3. Hold a marker at the screen edges and corners: does its label box sit on the marker, in both landscape directions? Turn away and back: does the dashed gyro-assisted label stay on target? (A wrong-direction movement means a sensor axis bug: report it.)
L4. HUD and controls: Fire (right thumb), Reload/Swap (left thumb), Exit must be reachable; nothing hidden by a camera cut-out or gesture bar; text readable.
L5. Menus (lobby, loadout, results) must remain usable in landscape.

Record results in a note and send them back; thresholds in `TrackingConfig` are unmeasured defaults to be tuned.

1. **Install + launch** on Realme C61 and vivo Y03. Device Check: everything green.
2. **Camera**: start a 2-phone match; preview visible behind HUD; Exit returns to menu and the camera light/indicator goes off.
3. **Marker detection range** (per phone, outdoors, 30 cm printed marker, then phone-screen marker): note the farthest
   distance where the label stays HIGH/MEDIUM at 5 m steps. Repeat with Low / Balanced / High profile.
4. **Distance accuracy**: marker at 5, 10, 20 m measured with a tape; compare HUD distance and +/- value. If the error is
   consistently one-sided, report it: the focal-length estimate may need a per-phone correction.
5. **Gyro-assisted labels**: look away briefly after locking a marker; the dashed label should stay on the person.
   If it moves the wrong way when you turn, report it (sensor axis problem).
6. **Combat**: FIRE at marker under the crosshair; target phone health drops on both phones within ~1 s; elimination
   shows on both; scores equal on both; results screens match.
7. **Network**: shared Wi-Fi AND hotspot modes; discovery list appears or manual IP works; walk away until NET turns
   STALE and note the distance; come back and check reconnection.
8. **Performance**: Diagnostics overlay (Settings): note render FPS, analysis ms, temperature after 10 min. 30 FPS is a goal, not a promise.
9. **Capacity**: any number of phones above 2 is a bonus; 24 needs 24 phones.

# Face Identity Mode: real-device checklist (POSTPONED: the face screens are hidden until `Features.FACE_UI` is switched on; nothing below has been measured)

Do these only with people who agreed to take part. Keep Marker Mode as the control.

1. **Build check:** Device Check shows "Face models ... inside this APK". If not, open the build step "Face models" (the build fails if they cannot be fetched).
2. **Consent + enrollment** (2 phones, 2 people): (requires enabling Features.FACE_UI in the source) host sets Identification = Face Identity; both tap consent; each phone enrolls the other.
   Note how long enrollment takes, whether the head-turn prompts are understandable, and the quality label shown.
3. **Retake / delete / withdraw:** retake an enrollment; delete one; withdraw consent on one phone and confirm the other phone shows
   "waiting for their consent" and the person shows as UNKNOWN in play.
4. **Recognition:** in a lit room, each person looks at the other phone at 1, 2, 3, 5 m. Record the farthest distance where the correct
   name appears (MEDIUM or HIGH) and how long it takes to lock. Repeat outdoors, with and without glasses/cap, backlit, and while walking.
5. **Unknowns:** a third person (not enrolled/not consented) walks into view: must show UNKNOWN. Try two people close together.
6. **Wrong-name test:** count any wrong names. Any single wrong name at MEDIUM/HIGH is a failure to report with lighting and distance.
7. **Photo/video spoof test** (own faces only): hold a printed photo, then a phone screen showing the person. Record whether the label
   became "photo-like motion: not targetable". Expect that a video can still pass.
8. **Combat:** shoot with the crosshair on a recognised face: damage appears on both phones; shots beyond the face range cap are rejected.
   Confirm the distance label says "face-size est." and compare with a tape measure.
9. **Performance (Realme C61, vivo Y03):** Settings > Diagnostics overlay: record render FPS, analysis ms, face detect/embed ms,
   temperature and battery drop after 10 minutes in Face mode vs Marker mode. Check that "PERF GUARD" appears when the phone heats up.
10. **Cleanup:** leave the match; confirm no face data remains (re-open the app: Face Identity Setup shows nobody enrolled).
11. **Marker Mode regression:** repeat the normal marker match and confirm nothing changed.
