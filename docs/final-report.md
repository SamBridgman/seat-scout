# Seat-Scout final project report

**Manak Jain, Sam Bridgman, and Zihuang Shu · Boston University CS 501**

Seat-Scout helps students use the time between classes. The phone answers where they can study, what conditions someone recently observed, and how to get there. The watch keeps the campus catalog and saved rooms within reach.

## What the phone and watch do

| Area | Demo behavior |
| --- | --- |
| Phone | Search study spaces, sort by location, review source and access information, save a room, open the campus map, and review seating and atmosphere before submitting a report. |
| Transit and walking | Read live Massachusetts Bay Transportation Authority (MBTA) predictions when available. The phone finds walking routes on-device from a bundled pedestrian network. Walking and arrival times are estimates. |
| Camera roll | Pick a campus sign photo. Machine Learning Kit (ML Kit) recognizes text on-device, and the student confirms a match before opening the map. |
| Watch | Browse the bundled catalog and offline map, save a room, and reopen it from **Saved spaces**. The paired-device study-plan feature uses the Wear OS Data Layer. Phone and watch bookmarks stay on their own devices. |
| Comments and rewards | Read live comments. Publishing or flagging a comment requires a verified BU email address. The demo build uses a labeled sample rewards round with no real prize. |

## Architecture and implementation

The phone follows Model–View–ViewModel (MVVM). Kotlin screens use Jetpack Compose to display state from `ScoutViewModel` and `CommentsViewModel`. Coroutines run requests outside the UI rendering path, and the screens collect `StateFlow` with lifecycle awareness. The phone polls reports every 30 seconds while the screen is active. [Phone navigation](../android/app/src/main/kotlin/edu/bu/seatscout/MainActivity.kt) · [Phone state](../android/app/src/main/kotlin/edu/bu/seatscout/ScoutViewModel.kt)

The catalog repository reads from Supabase. When a student submits a report, the report repository waits for Supabase to confirm the write and supply its timestamp before updating Room, the local SQLite cache. Successful refreshes replace the cache, including deletions. A failed refresh preserves the last confirmed rows, and an observation expires after 30 minutes. [Report repository](../android/app/src/main/kotlin/edu/bu/seatscout/data/SupabaseReportRepository.kt) · [Report freshness](../android/app/src/main/kotlin/edu/bu/seatscout/Reports.kt)

The watch uses native Android views and compiles against the same Kotlin catalog and map data. Bundling that data makes room browsing and maps usable without a phone connection. Each device uses private preferences for bookmarks. The phone sends study plans through the Wear OS Data Layer when devices are paired. [Watch activity](../android/wear/src/main/kotlin/edu/bu/seatscout/wear/WatchActivity.kt) · [Study plans and reminders](../android/app/src/main/kotlin/edu/bu/seatscout/StudyReminders.kt)

The catalog lists documented room attributes. Reports describe recent observations from the signed-in report account. Seating and atmosphere stay separate, and the UI shows unknown when fresh observations are missing. The team's experimental condition estimator remains in the repository for future integration.

## Testing, security, and accessibility

- **Build and tests.** Both debug APKs built and their signatures verified. The 25 Android unit tests cover catalog IDs, map coverage, routing, transit timing, photo matching, report freshness, and cache behavior. Android lint reported zero errors. An isolated database check exercised reports, comments, moderation, and rewards together. [Verification record](../android/VALIDATION.md)
- **Emulator checks.** The phone loaded the live catalog, comments, and MBTA departures. It opened the report form and map, and the rewards preview worked in airplane mode. On Wear OS, a bookmarked room remained saved after relaunch, and the offline map highlighted its building.
- **Debugging.** The combined build exposed a missing catalog reference on the watch. Keeping the shared catalog in the integration restored the Wear build. The live rewards endpoint returned 404, so the team kept the interface available as a sample preview.
- **Security and privacy.** Supabase row-level security limits report access to the account that owns each row. Comment policies require a verified BU email and withhold the author's account ID from readers. The photo picker grants access to the selected image, which the phone processes locally. Both apps require location permission for nearby results and disable cleartext traffic.
- **Accessibility.** The phone labels icon controls, uses text for conditions and errors, reserves 48 dp for key actions, and allows content to scroll. The watch uses labeled native buttons. A full TalkBack, large-text, and physical-watch rotary pass remains to be done.
- **Release readiness.** This is a debug demo build. Physical-device pairing, BU email-link delivery, and end-to-end live submissions remain unverified. Live rewards require the database migration and an organizer-managed round.

## Six-minute live demo

Use these handoffs to give each teammate time on the app and keep the presentation within five to seven minutes.

| Time | What to show |
| --- | --- |
| 0:00–0:40 | **Manak:** Set up the between-classes problem. Search Discover for a room and explain its access and condition labels. |
| 0:40–2:30 | **Sam:** Open the room, save it, and show the seating and atmosphere report form. Explain the Supabase write, Room cache, and stale-report behavior. |
| 2:30–4:15 | **Zihuang:** Grant location permission if prompted, show live T and bus predictions, and open the campus map. Explain the difference between a live prediction and an estimated walk. |
| 4:15–6:00 | Open the same building on the watch, bookmark a room, and reopen it from **Saved spaces**. If time permits, show the phone's labeled rewards preview. |

If live predictions are unavailable, show the retry state and switch to the offline map. During questions, each teammate can take the technical topic they demonstrated. Be ready to explain why reports expire, what stays local, and how comments protect account IDs.

## Responsible AI use and ownership

The team used OpenAI Codex as a helper for design exploration, architecture discussions, debugging, and documentation. We used Astryx as a design reference, Ponytail to keep changes small, and an architecture-design skill to discuss the boundaries between UI, state, and storage. Unslop helped review the demo copy, and Writing Guidelines helped edit the handoff. The apps use native Android components.

Example requests asked Codex to resolve branch conflicts and rebuild both APKs, smoke-test the phone and watch, and keep the rewards screen available without admin access. We treated generated suggestions as proposals. Build output, database checks, and emulator behavior drove the fixes and the report's claims. The team chose what to include and owns the code and presentation.

Git preserves contributions from Manak Jain, Sam Bridgman, and Zihuang Shu. The integration at `808de87` combined the campus and comments work. Commit `12b4e85` added the offline rewards preview. [Repository history](https://github.com/SamBridgman/seat-scout/commits/main/) · [Campus photo credits](library-photo-credits.md)
