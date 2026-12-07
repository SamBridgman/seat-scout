# Study Plans Implementation Plan

> **For agentic workers:** Execute the tasks below in order and verify each feature through its native entry point.

**Goal:** Add departure-based study sessions and a map-based plan for the next lecture, with reminders and a read-only Wear OS companion.

**Architecture:** The phone owns the lecture and reminder state. The phone and watch reuse the existing MBTA client and location code. Map layers depict the estimated journey on both basemaps.

**Tech stack:** Kotlin, Compose, Android alarms and notifications, Google Maps SDK, Wear OS Data Layer.

**Spec:** `docs/superpowers/specs/2026-12-07-study-plans-design.md`

## Checks

- [ ] Add and test a pure study-window calculation that accounts for walking both legs and arriving early.
- [ ] Integrate lecture editing, foreground location, and trip drawing into the existing Map tab. Check a feasible trip, no available study time, and permission denial.
- [ ] Tie the transit countdown to the selected MBTA prediction. Persist and schedule both reminders, including update, cancellation, expiry, and permission handling.
- [ ] Sync the active plan and reminder status to Wear OS, and display nearby live T and bus predictions using the shared client.
- [ ] Build and lint both APKs, run the phone unit tests, and verify the available emulator flows.
