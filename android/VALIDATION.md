# Verify the phone and watch builds

The December 8 demo build includes the Android phone app, Wear OS app, and offline contributor-rewards preview. The table records what was checked and where the demo still relies on a physical device or live account.

| Check | Result |
| --- | --- |
| Debug builds and unit tests | Both APKs built. The 25 Android unit tests passed. They cover catalog and map data, walking routes, nearby ranking, transit timing, study plans, photo matching, report expiry, and report caching. |
| Signatures and lint | Android's APK signature verifier accepted both packages. Android lint reported zero errors, with 29 phone warnings and 10 watch warnings. Warnings include dependency versions, backup configuration, and text localization. |
| Phone emulator | Opened the live Supabase catalog, a room, live MBTA departures, comments, the condition report form, and the campus map. The labeled rewards preview showed sample rankings and a winner in airplane mode. |
| Wear OS emulator | Browsed by campus and room, opened the offline map with the building highlighted, and verified that a bookmark survived force-stop and relaunch. |
| Database | An isolated PostgreSQL-compatible database accepted the report, history, comment, moderation, and rewards migrations together. Checks covered BU-only posting, hidden author IDs, anonymous condition reports, duplicate reward credits, and winner-only prize access. |
| Live project | The catalog returned 36 entries and public comments were readable. Anonymous authentication was enabled. The rewards endpoint returned 404, so the default build uses the offline preview. |

From `android/`, run the build and unit tests. Add `:app:lintDebug :wear:lintDebug` to check both modules with Android lint.

```powershell
.\gradlew.bat --max-workers=1 :app:assembleDebug :wear:assembleDebug :app:testDebugUnitTest
```

From the repository root, run the isolated rewards test with Node.js. It uses a local in-memory database.

```powershell
npm.cmd install --prefix android/app/build/reward-sql-check --no-save --ignore-scripts @electric-sql/pglite
node android/supabase/rewards.test.mjs
```

## Finish device and release checks

Test paired-device plan delivery, real campus photo recognition, location and transit on the demo devices, BU magic-link delivery, and live report or comment submission on a development account. Check large text, TalkBack, and watch rotary navigation on physical hardware. Use the default debug APKs for the classroom demo. [Final report](../docs/final-report.md)
