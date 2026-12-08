# Seat-Scout for Android and Wear OS

Seat-Scout helps Boston University students find study spaces and record seating and noise observations. The phone loads the campus directory from Supabase, and the watch uses a bundled directory for offline browsing. Each device keeps its own bookmarks. The phone keeps a local copy of reports it successfully submits to Supabase.

## Build and install

Open this directory in Android Studio with the bundled JDK and Android SDK 36 installed. Select the app module for a phone running Android 6 or later. Select wear for a Wear OS watch on API 30 or later. To build without starting an emulator, run these commands from this directory in PowerShell.

```powershell
.\gradlew.bat --max-workers=1 :app:assembleDebug :wear:assembleDebug :app:testDebugUnitTest
adb devices
adb -s PHONE_SERIAL install -r app/build/outputs/apk/debug/app-debug.apk
adb -s WATCH_SERIAL install -r wear/build/outputs/apk/debug/wear-debug.apk
```

Replace the serials with the device IDs from adb. Use the same signing certificate when updating an existing installation to retain local data. Gradle needs network access for dependencies on the first build.

## Supabase setup

Open your development project’s **Connect** dialog in Supabase and add the project URL and publishable key to `android/local.properties`. Use [local.properties.example](local.properties.example) as a reference and keep the `sdk.dir` entry that Android Studio adds. Rebuild the phone app after editing these values.

For Discover, the project needs a populated `public.study_area` table readable by the `anon` and `authenticated` roles. The [catalog repository](app/src/main/kotlin/edu/bu/seatscout/data/StudyAreaRepository.kt) lists the expected fields. To test submissions on a development project, enable anonymous sign-ins and apply [reports.sql](supabase/reports.sql) once after the catalog table exists.

## Contributor rewards

**Discover → Contributor rewards** shows a labeled sample leaderboard and winner in the default phone build. The preview works offline. To use live rewards, apply [rewards.sql](supabase/rewards.sql) after the reports schema, then build the phone APK with `./gradlew.bat :app:assembleDebug -PenableContributorRewards`.

New reports submitted during an active round earn one credit per account, room, and Boston calendar day. The five accounts with the most credits qualify, with ties broken by earliest first credit and then account ID. The live screen shows the ranking, deadline, and draw result using public contributor codes.

Open a round from the Supabase SQL Editor as the project owner. Here is an example with a seven-day window.

```sql
INSERT INTO public.reward_rounds (prize_label, starts_at, ends_at)
VALUES ('Campus bookstore gift card', now(), now() + interval '7 days')
RETURNING id;
```

After the round closes, draw one winner. The draw requires five contributors and records the finalists and winner.

```sql
SELECT public.reward_draw('<round UUID>'::uuid);
```

After obtaining the gift card, enter its redemption code in the SQL Editor. The winner can reveal the code from the same signed-in app session. Only the winner’s account can read it through the app.

```sql
UPDATE public.reward_rounds
SET gift_card_code = '<redemption code>'
WHERE id = '<round UUID>'::uuid AND winner_id IS NOT NULL AND gift_card_code IS NULL;
```

Reports currently use anonymous Supabase accounts. The public ranking identifies accounts by contributor code. The organizer handles gift-card purchase and any eligibility verification.

Run the rewards database test from the repository root. It uses an isolated in-memory database.

```powershell
npm.cmd install --prefix android/app/build/reward-sql-check --no-save --ignore-scripts @electric-sql/pglite
node android/supabase/rewards.test.mjs
```

## Map setup

The bundled offline map works immediately. It has 15 distinct street-address pins, selectable rooms, zoom and pan, and 953 segments of public road geometry. The coordinates describe buildings. Two libraries or multiple rooms can share one address. Pins come from the [City of Boston SAM locator](https://geocoder.boston.gov/arcgis/rest/services/SAMLocator/GeocodeServer). Streets come from [U.S. Census TIGERweb](https://tigerweb.geo.census.gov/arcgis/rest/services/TIGERweb/Transportation/MapServer).

To enable Google tiles, enable Maps SDK for Android and billing in the Google Cloud project. Restrict the Android key to Maps SDK for Android, package edu.bu.seatscout, and the SHA-1 of your signing certificate. Run `.\gradlew.bat :app:signingReport` to find the fingerprint. Add this line to android/local.properties and rebuild the phone APK.

```properties
MAPS_API_KEY=YOUR_RESTRICTED_KEY
```

Git ignores local.properties. Keep it out of source archives. The Android SDK reads the key from the built app manifest, so package and certificate restrictions matter. After rebuilding, the Map tab can switch between Google street tiles and the offline map. An enabled key, network access and compatible Google Play services are needed to see Google tiles. Space and stop links open Seat Scout’s campus map.

The phone computes walking paths and directions on-device using the bundled [Boston pedestrian network](app/src/main/res/raw/campus_walkways.json). The network is derived from the December 7, 2026 Boston extract of [© OpenStreetMap contributors](https://www.openstreetmap.org/copyright) and is distributed under the [Open Database License](https://opendatacommons.org/licenses/odbl/1-0/). Routing covers the BU campuses and nearby streets. Walking times are estimates, and coverage depends on mapped pedestrian access.

## Live MBTA departures

Tap **Live T and bus** on a building in Discover or **Show live departures** on a study-space page. The panel shows nearby stops, MBTA arrival predictions, approximate walking times and when to leave. It refreshes while the page is open.

The [MBTA V3 API](https://api-v3.mbta.com/) accepts small demo requests without a key. For local development with a key, add `MBTA_API_KEY=your_key` to `android/local.properties` and rebuild.

## Using the frontend

- **Discover** searches buildings, addresses, campuses and spaces. Saved places appear first. Tap **Near me** to use the phone’s location and rank both saved and other spaces by straight-line distance within their groups. Distance sorting also works in **Saved**. The campus photo opens the map. Building cards and details have credited photos, with campus photos labeled where needed. Power outlets uses documented amenities. Quiet now uses a fresh local observation. [Photo credits](../docs/library-photo-credits.md)
- **Find a place from a photo** opens Android’s Photos picker and reads the selected sign or map on the device. Choose a match to open its map pin. For emulator demos, import the [College of Communication photo](app/src/main/res/drawable-nodpi/library_communication.webp) and the [College of General Studies sign](demo-photos/college-of-general-studies.webp) into the emulator’s Pictures library.
- **Map** lets students explore buildings, switch campuses and open rooms. **Saved** retains selected rooms on that device.
- **Update conditions** records seating and atmosphere separately. Review both values before saving. Observations expire after 30 minutes. Room access and availability can change independently of published information. Each location links to its BU source.
- **Comments** shows the latest comments on each space. Anyone can read them. To post, request a sign-in link at a `@bu.edu` address and open it on the same Android device. Readers see “Anonymous” and the posting date. The database keeps a private account ID for each comment.
- **Watch** presents campus, building and room lists, bookmarks and an offline campus map that highlights the selected building.

## Enable comments in Supabase

1. Run [comments.sql](supabase/comments.sql) in the Supabase SQL Editor for the project that contains `public.study_area`. The app uses the existing `SUPABASE_URL` and `SUPABASE_PUBLISHABLE_KEY` in `android/local.properties`.
2. In Authentication, enable the Email provider and **Confirm email**. Use Supabase’s default **Confirm sign up** and **Magic link** templates. Under **URL Configuration**, add `edu.bu.seatscout://comment-sign-in` to **Redirect URLs**. SeatScout uses that URL with PKCE to finish sign-in on the Android device that requested the link. [Supabase mobile redirects](https://supabase.com/docs/guides/auth/native-mobile-deep-linking)
3. Set the **Before User Created** Auth hook to `public.seat_scout_bu_signup`. It restricts new permanent accounts to `@bu.edu` and allows the anonymous accounts used by condition reports. Keep anonymous sign-ins enabled for those reports. The comments table independently requires a verified BU email for every post. [Auth hook setup](https://supabase.com/docs/guides/auth/auth-hooks/before-user-created-hook?language=sql)

Supabase’s built-in mailer only delivers to approved project team addresses and has a low send limit. Use a pre-authorized `@bu.edu` inbox for the demo. [Built-in mailer limits](https://supabase.com/docs/guides/auth/auth-smtp)

Run [comment_reports.sql](supabase/comment_reports.sql) after the comments migration to enable **Report** on discussion comments. A verified BU account can report each comment once. Project admins can review the private `location_comment_reports` table in Supabase and look up the comment by ID.

## Where to make changes

| Feature | Source under this directory |
| --- | --- |
| Shared room IDs, metadata, source links, catalog | shared/src/main/kotlin/edu/bu/seatscout/ |
| Phone screens and routing | MainActivity.kt, BrowseScreen.kt, SpaceDetails.kt, ReportScreen.kt |
| Geographic pin data and map interaction | CampusCoordinates.kt, CampusMap.kt, OfflineCampusMap.kt, GoogleCampusMap.kt |
| Read a sign and rank catalog matches | PhotoLocationFinder.kt, PhotoMatch.kt |
| Phone state and persistence | ScoutViewModel.kt, Reports.kt |
| Glass dock and shared visual components | Glass.kt, StudyUi.kt |
| Standalone watch UI | wear/src/main/kotlin/edu/bu/seatscout/wear/WatchActivity.kt |

Phone Kotlin files live in app/src/main/kotlin/edu/bu/seatscout/. Update the research inventory and shared catalog together when a room changes. A new street address also needs a geocoded pin and coverage inside the bundled street map.

## Contract for the backend partner

Choose a provider, authentication scheme, write authorization and report aggregation policy before connecting the shared service. Implement ReportRepository in Reports.kt and select it in SeatScoutApp.repository. The existing Room repository is the offline reference.

- `reports: Flow<List<Report>>` emits the latest observation per stable areaId. A read failure surfaces as ScoutState.readFailed. Maintain stable catalog IDs so existing reports and bookmarks still resolve.
- `save(area, seats, atmosphere)` must return after a durable write and throw on failure. The review screen retains the draft on failure. Use server timestamps in Unix epoch milliseconds. Map Seats and Atmosphere explicitly. A future timestamp or an age of 30 minutes or more produces unknown conditions.
- Define how multiple student reports are combined and how conflicting, stale or pending observations appear. Update the local-only wording when shared delivery is implemented. Scope writes and saved data to the signed-in user. Test posting on one device and observing the result on a second device before inviting students.
- Keep the on-device photo processing path independent of account and reporting APIs. The current frontend needs no image storage service.

Published BU pages were reviewed on November 16, 2026. Campus coordinates were matched on November 18, 2026. See the accompanying campus research and validation notes for source coverage and checks performed.
