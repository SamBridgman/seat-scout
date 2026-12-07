# Seat Scout study plans

Help BU students fit a study session between where they are and where they need to be. Keep editing on the phone and show the active plan, reminders, and nearby MBTA departures on the watch.

## Phone

- In the existing live departures panel, tap a departure to see available study minutes and the time to leave the building. Reuse the current walking estimate and boarding buffer. Show an explicit time to leave now when a departure is no longer reachable. Follow the selected departure across refreshes and update its reminder when the prediction changes. Preserve the last known leave time with a timestamp when the feed is unavailable.
- In the existing Map tab, let the student enter, edit, or clear their next lecture's date, time, and building. Offer the existing mapped buildings and allow a class pin for other locations. Show the device's current position while the app is open and location permission is granted. A denied or missing fix leaves the map usable and explains what is needed to calculate a plan.
- Rank candidate study spaces by estimated usable study time after both walking legs and a class-arrival buffer. Show the selected space and three-point journey on the map. Label the map connections and walking times as estimates and use the existing directions handoff for navigation. If no space leaves a usable study window, show the direct-to-class option.
- Keep one next lecture and one selected transit departure. Let students set or cancel the leave reminders in those flows. Android notifications open the corresponding plan. Reschedule an existing reminder when its plan changes and cancel it when the plan is cleared or expires. Explain notification or timing permissions when the user sets a reminder.

## Watch

Show the active plan's destination, leave-by time, and reminder status in the existing watch home screen. Sync the phone's plan over the paired-device Data Layer and use Android notification bridging for watch alerts. Show the next T and bus predictions near the watch's current location, with explicit permission, stale-data, and no-prediction states. Reuse the existing MBTA request and parsing logic. Lecture and departure selection stay on the phone.

## Approaches

- **Phone editing with a watch companion.** The phone owns the plans and the watch displays the synced result. The user chose this approach and asked for nearby T and bus predictions on the watch.
- **Editing on both devices.** Editing from the watch would require duplicate pickers and a policy for conflicting edits. It offers extra flexibility at the cost of more complexity before the presentation.

## Verification

Build both APKs. Check a feasible class plan and a too-short gap, permission denial, departure changes, reminder creation and cancellation, and a paired watch showing a synced plan and nearby departures. Clearly identify any device behavior the available test setup cannot verify.
