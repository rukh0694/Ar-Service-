# Milestone O phone test plan: Visual ID

Phones: Realme C61 and vivo Y03 (4 GB RAM), same CARE 2.5.0-o APK on both.
Record for every test: phone model, lighting, distance, result, screenshot/video.

## Setup
1. Install the GitHub-built APK. If signature conflict, uninstall old CARE first
   (this deletes saved HUD layout/settings), then install.
2. Host: Play > Create match > Identification: Visual ID (marker-free). Note the code.
3. Guest joins, taps I'm ready.
4. Both: Visual ID Setup > I CONSENT to visual registration.
5. Each phone registers the other player: front, back, left, right, walking.
   Confirm the capture screen says "Person detected" before each capture.
6. Host starts the match.

## Tests
1. Single person front at 2 m, 4 m, 6 m, 10 m: box, skeleton, name, confidence, distance.
2. Back view at the same distances: name must stay correct or become UNKNOWN, never wrong.
3. Left and right side views while turning slowly.
4. Two people in view together (needs a third person or Marker Mode comparison for identity):
   both boxes tracked, no duplicate name.
5. Two people in similar clothing colours: expect UNKNOWN rather than a wrong name.
6. Cross paths: walk past each other; check identities do not swap.
7. Occlusion: step behind a door/furniture for 1 s, 3 s, 6 s; check LOW/LOST then recovery.
8. Leave and re-enter the camera view from each side.
9. Non-player bystander in view: must show UNKNOWN and must not be targetable.
10. Fire at HIGH/MEDIUM target: hit syncs. Fire at UNKNOWN/LOW/LOST: no hit.
11. Grenade at identified target; medical kit; Run; ADS; scope; reload; switch; inspect.
12. Squad mode: ally shown as ALLY, friendly fire off blocks ally hits.
13. Withdraw visual consent in pause menu: other phone must stop naming/targeting you.
14. Five minutes in MAX: note lag, heat, battery drop, crashes, diagnostics RTMO ms/FPS.
15. Repeat indoors, outdoors, bright sun and low light.
16. Marker Mode comparison: same distances, note which mode detects first/more reliably.

## Report back
- Did the APK install and open on each phone?
- Registration: which views captured easily, which failed?
- Correct name / UNKNOWN / wrong name at each distance and view.
- Any identity swap, duplicate name, crash, black screen or extreme lag.
- Diagnostics screenshot showing RTMO ms and FPS.
