# Workday preview (beta 2.0-beta01)

A deliberately read-only first prototype behind the Time Schedules screen. It accepts an explicit, dated roster of up to 14 days, validates dates and 24-hour times, highlights overnight shifts, rejects overlapping intervals, and refuses partial previews when any row is invalid. Blank or absent days are unspecified, never inferred as a holiday. An OFF row describes the shift start day (an overnight shift from the previous day can still end on that day).

No schedule is written, no alarm is armed, no phone audio is changed, no permission is requested, and the pasted roster remains in memory only. The entry does not use a ViewModel, logging, telemetry, cloud processing, or persistent storage. Existing location and time routines are untouched.

## Verification

Standalone Java checks run with a Java 17-capable compiler. Android entry-point verification still requires the configured GMS Android SDK and connected device. From Time Schedules, tap **Preview a work roster (beta)**, use the sample, review dates, try an invalid/overlapping input, then navigate back and verify existing schedules are unchanged. A change to pasted text must clear the previous preview. Verify airplane mode and rotation/back behavior (the draft intentionally does not persist). Validate API 24+ and no release data changes before any Play beta upload.

Future integration should store confirmed dated shifts separately from recurring weekly schedules and require explicit review before scheduling. Billing and actual automation are out of scope for this prototype.
