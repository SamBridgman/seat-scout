# Build and run Seat-Scout on Android and Wear OS

Build the phone and watch from the same Android Studio project. The phone uses Supabase for the live catalog, reports, and comments. The watch can browse its bundled catalog and map offline.

## Build and install

1. Open this `android/` directory in Android Studio. Use its bundled Java Development Kit (JDK) and install Android Software Development Kit (SDK) 36.
2. To use live phone data, configure a Supabase project before building. Use an Android 6 or later phone, or a Wear OS watch on API level 30 or later.
3. Run the build from this directory in PowerShell. The first build needs network access for dependencies.

```powershell
.\gradlew.bat --max-workers=1 :app:assembleDebug :wear:assembleDebug :app:testDebugUnitTest
```

Use Android Studio to run the `app` and `wear` modules on their respective devices. To install from the terminal, run `adb devices` to find each serial and replace `phone_serial` and `watch_serial` below.

```powershell
adb -s phone_serial install -r app/build/outputs/apk/debug/app-debug.apk
adb -s watch_serial install -r wear/build/outputs/apk/debug/wear-debug.apk
```

Use the same signing key when replacing an installation to keep its local data.

## Set up Supabase

Keep the `sdk.dir` line in `android/local.properties`. Add the project URL and publishable key using the example file, then rebuild the phone app. The project needs a populated `public.study_area` table readable by the `anon` and `authenticated` roles. Keep `local.properties` out of Git and use a publishable key. [Local settings example](local.properties.example) · [Catalog fields](app/src/main/kotlin/edu/bu/seatscout/data/StudyAreaRepository.kt)

- **Condition reports.** Enable anonymous sign-ins. On a development project with the catalog table, run [reports.sql](supabase/reports.sql) once.
- **Comments.** Run [comments.sql](supabase/comments.sql), then [comment_reports.sql](supabase/comment_reports.sql) for moderation. Enable the Email provider and **Confirm email**. Use the default confirmation and magic-link templates.
- **Comment sign-in.** Add `edu.bu.seatscout://comment-sign-in` to **Redirect URLs** and select `public.seat_scout_bu_signup` as the **Before User Created** Auth hook. The hook permits anonymous report accounts and restricts permanent sign-ups to `@bu.edu`. Request and open the link on the same Android device. Supabase's built-in mailer only delivers to approved project team addresses. [Mobile redirects](https://supabase.com/docs/guides/auth/native-mobile-deep-linking) · [Mailer limits](https://supabase.com/docs/guides/auth/auth-smtp)

## Show contributor rewards

Open **Discover → Contributor rewards** to show an offline sample leaderboard and winner. The preview awards no prize.

To run a live round, apply [rewards.sql](supabase/rewards.sql) after the reports schema. Then rebuild the phone with `./gradlew.bat :app:assembleDebug -PenableContributorRewards`. The organizer creates a dated round in `public.reward_rounds` and calls `public.reward_draw` with the round ID after it closes. A draw requires five qualifying accounts. The organizer enters the gift card code on the winning round, and the winner can reveal it from their signed-in app session.

An active round credits one report per account, room, and Boston calendar day. The top five qualify. Ties go to the earliest first credit, then account ID. Public rankings show contributor codes.

## Try the native features

- **Discover.** Search campus, building, room, or address. **Near me** requests location permission and sorts by straight-line distance within saved and unsaved groups.
- **Photo lookup.** Use **Find a place from a photo** to pick a campus sign and confirm a match. Load a sample campus sign into the emulator's Pictures library before the demo. [College of General Studies sample photo](demo-photos/college-of-general-studies.webp)
- **Live transit.** Open **Live T and bus** from a building card or **Show live departures** from a room. The Massachusetts Bay Transportation Authority (MBTA) API supplies arrival predictions. An `MBTA_API_KEY` in `local.properties` is optional for small demo requests. [MBTA V3 API](https://api-v3.mbta.com/)
- **Report and save.** Choose a seating and atmosphere value and review the report. Confirmed reports expire from current conditions after 30 minutes. Bookmarks stay on the device.
- **Watch.** Choose a campus, building, and room. Open the offline map or save the room and find it under **Saved spaces**.

## Maps and source credits

The offline map includes a pin for each of 15 distinct building addresses. Rooms can share an address. The phone computes walking routes on-device from the bundled pedestrian network. Walking times are estimates. [Boston address locator](https://geocoder.boston.gov/arcgis/rest/services/SAMLocator/GeocodeServer) · [U.S. Census road geometry](https://tigerweb.geo.census.gov/arcgis/rest/services/TIGERweb/Transportation/MapServer) · [Campus photo credits](../docs/library-photo-credits.md)

The bundled pedestrian network uses a December 7, 2026 Boston extract of OpenStreetMap. The data is available under the Open Database License. [© OpenStreetMap contributors](https://www.openstreetmap.org/copyright) · [Open Database License](https://opendatacommons.org/licenses/odbl/1-0/)

For optional Google tiles, enable Maps SDK for Android and billing, then set `MAPS_API_KEY` in `local.properties`. Restrict the key to the Android Maps SDK, package `edu.bu.seatscout`, and the signing certificate's SHA-1 fingerprint. Use `.\gradlew.bat :app:signingReport` to find the fingerprint. Google tiles need network access and compatible Google Play services.

## Source and verification

The `app/` module owns the phone screens and Supabase repositories. `wear/` owns watch screens. `shared/` contains the room catalog, map data, transit logic, and study-plan types. [Final report](../docs/final-report.md) · [Verification commands and results](VALIDATION.md) · [Native design notes](DESIGN.md)
