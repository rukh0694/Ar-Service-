# CARE Milestone N phone test plan — full HUD editor + complete-screen 1x landscape

Build: version 2.4.0-n (versionCode 18), built by GitHub Actions.

## HUD editor
1. Open CARE → Settings → Open full HUD editor.
2. Confirm the editor opens in landscape and fills the complete phone screen.
3. Drag FIRE, ADS, RUN, SCOPE, RELOAD, GRENADE, MEDICAL, SWITCH, Pause and Settings.
4. Tap FIRE, press Size + / Size − and Opacity + / Opacity −.
5. Press Done; confirm Settings returns to portrait.
6. Reopen the editor; confirm positions/size/opacity were saved.
7. Press Reset; confirm every button returns to the original layout.
8. Customize again, start a match, and confirm the same layout is used in game.
9. Confirm FIRE hold, RUN hold, ADS hold, RELOAD, GRENADE, MEDICAL and SWITCH tap/long-press still work at the new positions.

## Complete-screen 1x camera
1. Start a match in landscape.
2. Confirm the camera fills the complete phone screen with no black bars and no small square/rectangle.
3. Confirm the image is not stretched: people/objects keep natural proportions.
4. Compare with the stock camera app at 1x: CARE should look natural, not very zoomed and not ultra-wide/far.
5. Confirm crosshair is at screen centre and marker/face brackets stay on the player.
6. Rotate to the other landscape direction; confirm full-screen view and controls remain usable and outside the camera cutout.
7. Leave the match; confirm menus return to portrait with system bars visible.

Report: phone model, screenshot of editor, screenshot/video in match, and any button that cannot be dragged or any camera zoom/stretch problem.
