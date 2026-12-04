# SRE: backoffice

- Runbook: `docs/RUNBOOK.md` (start-up, symptom table, backups, health checks, limits).
- Health: `GET /api/ping`. The backoffice Overview shows device connections (last seen within 90 s), late kitchen orders and open tills.
- Demo SLO: device changes visible on other devices within 5 s (1.5 s poll plus render).
- Failure behaviour:
  - Server down: the kiosk pauses ordering (offline bar, checkout blocked); the till cannot charge but shows its cached queue; the kitchen and board show the last known orders with an offline note.
  - Revoked device: it returns to setup within one poll.
- Single point of failure: the laptop. Acceptable for a demo; production would need a hosted server or a hot spare.
