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

## Map setup

The bundled offline map works immediately. It has 15 distinct street-address pins, selectable rooms, zoom and pan, and 953 segments of public road geometry. The coordinates describe buildings. Two libraries or multiple rooms can share one address. Pins come from the [City of Boston SAM locator](https://geocoder.boston.gov/arcgis/rest/services/SAMLocator/GeocodeServer). Streets come from [U.S. Census TIGERweb](https://tigerweb.geo.census.gov/arcgis/rest/services/TIGERweb/Transportation/MapServer).

To enable Google tiles, enable Maps SDK for Android and billing in the Google Cloud project. Restrict the Android key to Maps SDK for Android, package edu.bu.seatscout, and the SHA-1 of your signing certificate. Run `.\gradlew.bat :app:signingReport` to find the fingerprint. Add this line to android/local.properties and rebuild the phone APK.

```properties
MAPS_API_KEY=YOUR_RESTRICTED_KEY
```

Git ignores local.properties. Keep it out of source archives. The Android SDK reads the key from the built app manifest, so package and certificate restrictions matter. After rebuilding, the Map tab can switch between Google and offline maps. An enabled key, network access and compatible Google Play services are needed to see Google tiles. “Open in maps” on a space opens an installed map application.

## Live MBTA departures

Tap **Live T and bus** on a building in Discover or **Show live departures** on a study-space page. The panel shows nearby stops, MBTA arrival predictions, approximate walking times and when to leave. It refreshes while the page is open.

The [MBTA V3 API](https://api-v3.mbta.com/) accepts small demo requests without a key. For local development with a key, add `MBTA_API_KEY=your_key` to `android/local.properties` and rebuild.

## Using the frontend

- **Discover** searches buildings, addresses, campuses and spaces. Saved places appear first. Tap **Near me** to use the phone’s location and rank both saved and other spaces by straight-line distance within their groups. Distance sorting also works in **Saved**. The campus photo opens the map. Building cards and details have credited photos, with campus photos labeled where needed. Power outlets uses documented amenities. Quiet now uses a fresh local observation. [Photo credits](../docs/library-photo-credits.md)
- **Find a place from a photo** opens Android’s Photos picker and reads the selected sign or map on the device. Choose a match to open its map pin. For emulator demos, import the [College of Communication photo](app/src/main/res/drawable-nodpi/library_communication.webp) and the [College of General Studies sign](demo-photos/college-of-general-studies.webp) into the emulator’s Pictures library.
- **Map** lets students explore buildings, switch campuses and open rooms. **Saved** retains selected rooms on that device.
- **Update conditions** records seating and atmosphere separately. Review both values before saving. Observations expire after 30 minutes. Room access and availability can change independently of published information. Each location links to its BU source.
- **Watch** presents campus, building and room lists, bookmarks and an external map action. Phone-to-watch account or report synchronization belongs to a later backend integration.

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
