# Handoff

**From:** Delivery (DevOps + SRE)
**To:** User / next session

- **Deliverable:** `server/` (store server, backoffice, board) and `app/` (Android: setup, kiosk, cashier, kitchen, board).
- **Run:** see README sections 1–3. **Ops:** docs/RUNBOOK.md.
- **First thing to check:** the GitHub "Build" workflow. The APK job is the first real Android compile. If it fails, the error goes to the SDE with `decisions/sde/backoffice.md` as context.
- **Then:** follow the manual device script in `reviews/2026-12-04-qa-report.md`.
- **Known debt:** `decisions/sde/backoffice.md`.
