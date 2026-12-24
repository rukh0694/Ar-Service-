# HUD layout — ADS / Scope / Reload / Weapon-switch (implemented in Milestone C, awaiting Ajmal review)

Based on Ajmal's supplied gameplay screenshot. Ajmal said to proceed to Milestone C on 22 Dec 2026; this layout was implemented as proposed and remains open to his changes after phone testing.

## Kept exactly from the screenshot
Top-centre Blue/Match/Timer/Red panels; pause top-left; settings top-right; kill feed upper-left; team roster right; name+HP brackets; centre crosshair; bottom-left HP + ammo; bottom-centre grenade (2) and medical kit (3) slots; large circular FIRE button right; first-person weapon lower-right; Run button bottom-right (kept); score toast bottom-left.
Removed from the screenshot layout: the bottom-centre aerial slot and the bottom-right posture button. No virtual movement stick.

## Proposed additions
- ADS: circular button immediately left/below FIRE, reachable by right thumb without leaving FIRE; hold to aim, release to return. Icon: crosshair-in-circle. Disabled while sprinting (Run held).
- Scope: smaller circular button above ADS, only enabled for optic weapons (sniper; rifle if optic fitted); tap toggles live scope, tap again/FIRE-hold behaviour to confirm. Greyed with slash when weapon has no optic.
- Reload: circular button left of the bottom-centre utility slots, above the ammo panel's right end; shows circular progress during reload. Also auto-prompt on empty magazine (no auto-reload without tap, to confirm).
- Weapon switch: tap the ammo/weapon panel (bottom-left) to switch primary/sidearm, plus a small swap icon on that panel so it is discoverable; weapon name + ammo update in place.
- Run: bottom-right as in screenshot, hold to sprint; while held, ADS/FIRE disabled and weapon lowers (Milestone E/G animation).

## Questions for Ajmal
1. ADS hold vs toggle? Proposal: hold.
2. Scope tap-toggle vs hold? Proposal: tap toggle for sniper.
3. Reload auto on empty, or manual only? Proposal: manual, with on-screen prompt.
4. Switch by tapping ammo panel acceptable, or dedicated button? Proposal: panel tap + icon.
