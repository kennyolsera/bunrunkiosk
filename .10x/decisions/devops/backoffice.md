# DevOps: backoffice

- CI: `.github/workflows/build-apk.yml` (workflow "Build")
  - job **server**: Node 24, `npm test`, uploads the `bunrun-server` artifact (excluding data and tests)
  - job **apk**: JDK 17, `assembleDebug`, uploads `BunRunStore-debug-apk`
- Deploy: copy `server/` to the store laptop and run `node server.js`. Install the APK on the tablets and pair them.
- Rollback: keep the previous server folder and APK. The DB schema is additive (CREATE IF NOT EXISTS), so an older server can open a newer DB only if no columns changed (true today).
- Data reset: delete `server/data/`.
