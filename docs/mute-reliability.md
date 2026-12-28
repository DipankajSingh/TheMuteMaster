# Re-entry reliability branch — verification required

Observed report: entering a saved region silences the device; manually increasing volume, leaving, and re-entering on a later day fails to mute and no Auto-Muting Active notification appears. That symptom cannot prove that the native ENTER event was delivered. The prior implementation discarded the entire active-trigger set when the ringer moved to normal, confused occupancy with sound ownership, allowed later rules to loosen earlier ones, and skipped media restoration when ringer was normal.

## Changes
- Keep per-rule eligibility until the corresponding EXIT/end/delete. Track per-channel ownership, original value, last applied value, and overrides separately. A manual change suppresses the rules active on that channel; a new rule can start a new session, and EXIT expires that rule's override. Duplicate ENTER preserves it.
- Resolve overlapping rules by the strictest remaining target; keep a pre-existing stricter ringer setting. Respect an explicit null ringer policy and restore media independently. A final exit never overwrites a subsequently changed current volume.
- Keep the rule service alive on manual ringer adjustment, retry service start when a valid ENTER is received, and stop it once no rules remain. Ignore ENTER for stale or disabled zones.
- Record a bounded local-only trace (80 entries, timestamps, transition/registration/service outcomes and audio-state counts). No coordinates/address/zone names; no new analytics transport. Exclude transient mute state and diagnostic preferences from cloud backup and device transfer. Saved zone/schedule backup behavior is unchanged and requires separate policy review. For a debuggable build read with `adb logcat -s MuteDiagnostics:D` or `adb shell run-as com.dipdev.themutemaster cat shared_prefs/mute_diagnostics.xml`.
- Attempt a bounded refresh of enabled geofence registrations at app open and on GMS geofence-unavailable events; no continuous GPS polling. This cannot guarantee Android delivers future events. Successful registration and failure are separately recorded.
- Keep existing Room schema, app ID, release version, and signing unchanged. Legacy state with active IDs is migrated conservatively; a previously erased trigger cannot be inferred.

## Verification
The standalone Java 21 policy check compiled and passed 14 assertions without Android dependencies. Gradle/Android/Robolectric and real-device tests have **not** yet run. On a configured SDK/checkout:
```sh
./gradlew :app:testGmsDebugUnitTest :app:testHmsDebugUnitTest
./gradlew :app:assembleGmsDebug :app:assembleHmsDebug
```

Before any release, test both flavors and Android versions/devices (especially aggressive background restrictions):
1. Enter a non-sensitive test zone in normal mode; confirm ENTER, service notification, and sound state. Change ringer to normal; verify rule remains active and volume change persists. Exit; re-enter after a stable outside interval, screen off; verify fresh mute, service start, and trace. Repeat on a later day.
2. Same while changing **media** only; verify independent ownership and final restore, including media-only rules with normal ringer and custom volumes. Old-release ADJUST_MUTE migration requires real-device testing.
3. Two overlapping regions and schedule+region, opposite arrival/order, duplicate and stale callbacks, strictest policy ends first/last. User manually changes a channel mid-session; new rule starts while other rules remain. Verify intentional system DND is not disabled.
4. Disable/delete an active region with no recent location or revoked background access. Verify no stale trigger after successful unregister, and delayed ENTER ignored.
5. Kill process, reopen, reboot, revoke/re-grant permission, location services unavailable/recovered. Verify registration result traces and that refresh does not reset a live manual override. Long gaps/missing OS callbacks still need validation; no claim of guaranteed geofence delivery.
6. Upgrade a disposable v1.8 install while muted and manually overridden; verify preferences/Room records, restoration, and future sessions. Test failure of an audio write and service launch without losing rules.
7. Repeat overnight and weekday-only schedules. The new schedule reconciliation and boundary policy need Android and physical-device validation; this branch does not claim to solve every scheduler edge case.

Do not merge to master or publish based on standalone checks alone.

## Follow-up: schedule lifecycle (Dec 28)
- Derive each interval from the selected start weekday; overnight end carries to the following day. Use inclusive start, exclusive end; reject equal endpoints as an empty interval (new edits explain why).
- Reconcile against actual time rather than a delayed callback's start/end flag. Re-evaluate after boot, app open, time/timezone changes and exact alarm permission grant, and after writing or deleting a schedule. Cancel stale alarms and release only the corresponding schedule rule. Existing location rules remain in control.
- Wait until schedule database changes and reconciliation complete before navigating after save/delete. Show an error if the operation fails.
- Twenty deterministic Java schedule-window checks (including weekday-only overnight, timezone/DST, delayed event, equal endpoints and invalid days) and the fourteen existing mute-session checks passed in the cloud. The Java runtime compiler used source/target 17; the full Android build remains **unverified**. The cloud environment lacks the Android SDK and Gradle 9.6.0 download failed with Network is unreachable. No device test was attempted.
- Remaining release gates: full GMS/HMS Android build, Android unit and instrumentation coverage, missed native geofence transition reconciliation, physical-device validation, and remaining review findings.
