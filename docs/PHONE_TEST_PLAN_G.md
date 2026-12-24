# CARE Milestone G phone test plan (includes earlier checks)

Build: replace workflow, delete older ZIPs, upload CARE-Android-Source-G.zip only, run Build CARE APK (step: "Milestone G combat controls"). Install both phones, 2-player match minimum.

Rules in this build (starting counts are Ajmal's; other values are defaults to adjust after testing):
Grenade: start 2, 70 damage, max 25 m, 1.2 s fuse, 3 s cooldown, needs identified target.
Medical: start 3, +50 HP over 3 s, interrupted by firing or taking damage.
Run: hold to sprint, stamina drains in ~5 s and regenerates; firing/ADS/grenade/medical disabled while sprinting (host-enforced).

G checks:
- G-1 HUD shows GRENADE 2 and MEDICAL 3 at match start on both phones.
- G-2 Aim at identified opponent, tap GRENADE: count drops to 1, explosion sound after ~1.2 s, opponent HP drops 70, kill feed shows grenade hit. Both phones agree.
- G-3 Grenade with no target / teammate / too far: refused with message, count unchanged.
- G-4 Use both grenades: button disables at 0. Respawn refills to 2.
- G-5 Take damage, tap MEDICAL: HEALING shows, HP +50 after 3 s, count drops. Both phones agree.
- G-6 Start healing then fire: healing cancels. Start healing then take damage: cancels.
- G-7 Medical at full HP refused. At 0 kits button disables. Respawn refills to 3.
- G-8 Hold RUN: SPRINTING + stamina falls, weapon lowers, FIRE/ADS do not work. Release: stamina regenerates, firing works.
- G-9 Hold RUN until stamina empty: sprint stops by itself.
- G-10 Host and client both test grenade/medical/run (host has no advantage). Counts/HP/stamina match on both screens.
- G-11 Elimination by grenade scores correctly and respawn works.

Report per phone: model / Android / earlier pass-fail / G-1..G-11 / rule values you want changed.
