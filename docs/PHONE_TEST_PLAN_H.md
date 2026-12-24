# CARE Milestone H phone test plan (multiplayer hardening)

Build: replace workflow, delete older ZIPs, upload CARE-Android-Source-H.zip only, run Build CARE APK (step: "Milestone H multiplayer hardening"). Install both phones.

Test in this order, recording each result per phone pair:
- H-1 Same Wi-Fi: host creates room, client joins by discovery. Note join time.
- H-2 Hotspot: host phone hotspot ON (mobile data can stay OFF), client joins hotspot then room. Note join time.
- H-3 Manual IP join if discovery fails. Note which method worked.
- H-4 Full match 5 minutes: HP/ammo/score/counts agree on both screens; note network label (GOOD/FAIR/POOR) and any delay you feel.
- H-5 Client Wi-Fi OFF for 10 seconds mid-match, then ON: client should show reconnecting and return to same player/HP/score without rejoining lobby.
- H-6 Client app backgrounded 30 seconds, return: state correct or reconnects.
- H-7 Host eliminates client and client eliminates host: both score; host has no advantage.
- H-8 Walk to edge of Wi-Fi/hotspot range until connection drops; note distance/obstructions and whether reconnect recovers.
- H-9 Airplane mode on client mid-match 15 seconds, off: reconnect result.
- H-10 If more phones available: repeat with 3, 4, then more players. Record count, join success, lag, heat. 24 is a target to prove gradually, not a claim.

Report: phones / Android / Wi-Fi or hotspot / H-1..H-10 / player count reached / exact failure step.
