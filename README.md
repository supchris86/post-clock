# Post Clock

**Post Clock** is the clock app for the Post family of apps (Post, Post Calendar, Post Contacts, Post Drive): World
Clock, Alarms, Bedtime, Stopwatch and Timer in Post's Material 3 Expressive look, **synced with
[Mailflare](https://github.com/supchris86/mailflare)'s Clock** — the same clock as `clock.williamsfyi.com`, Chrome's
notifications and Clock for Pebble.

It is built on **[Clock](https://github.com/BlackyHawky/Clock)** by BlackyHawky (itself built on the Android Open
Source Project's DeskClock), and keeps its proven alarm engine: alarms ring on the phone by themselves, even offline,
with Clock's alarm screen and its ways to stop one — flip or shake the phone, the power or volume buttons, or math
problems — plus its widgets, screensaver and quick settings tiles. Like Clock, Post Clock is free software under the
**GNU General Public License v3.0** (see [LICENSE](LICENSE)); see [README-Clock.md](README-Clock.md) for Clock's own
description.

## What Post Clock adds

| Tab | What you can do |
| --- | --- |
| World Clock | A big railway-style clock (Clock's face from the web, with a sweeping red seconds hand), then each city with its own little face — white by day, dark at night — its time, and its day and hours from yours. Add any city; move or remove one with a tap |
| Alarms | The next alarm, big, and how long until it rings. Every alarm with its time, label, repeat days and an on/off switch; a new or changed alarm gets the time, repeat days, label and snooze (9 minutes, like the web) |
| Bedtime | A 24-hour dial: drag the moon (bedtime), the bell (wake up) or the whole night; the hours of sleep; days; a reminder before bed; and Sleep Analysis for the last seven nights |
| Stopwatch | Digital or analog (swipe), laps with the fastest in green and the slowest in red |
| Timer | Type the length like a phone keypad, or tap a preset; a ring that empties as it runs, with when it ends; pause, +1:00 and cancel |

- **Sync:** Post Clock signs in with your Mailflare email and password (and an authenticator code if your account
  asks), keeps Mailflare's 30-day session (never your password), and reads and saves your clock through the Worker's
  Clock API (`/pebble/clock/api/…`), saving only the part that changed with the revision it started from, exactly
  like the Clock page. If another device saved first, Post Clock takes that copy and makes its change again.
- **Rings by itself:** every alarm, Bedtime's wake-up and the timer are handed to Clock's engine on the phone, so
  they ring on time with no connection. Edits made offline wait and go out when the phone is back online.
- **Stop and Snooze everywhere:** stopping or snoozing on the phone stops it on the web, in Chrome and on the Pebble,
  and the other way round: the Worker wakes the phone with an encrypted Firebase message whenever the clock changes.
- **Alarms from anywhere:** an alarm set with the Google Assistant or another app joins your Mailflare clock too.

## Setting up

- In Post's Firebase project, add an Android app for `com.post.clock`, download `google-services.json` and put its
  whole contents in this repository's **POST_FIREBASE_CONFIG_JSON** Actions secret. Without it Post Clock still syncs
  every 15 minutes and whenever it is open.
- The Mailflare Worker needs the Post Clock wake-ups (`POST /pebble/clock/api/app-push`), in Mailflare's
  `worker/WORKER.js` since December 2026.

## Building

```
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest --tests "com.williamsfyi.*"   # tests and the store screenshots (app/build/store-screenshots)
```

Release builds are unsigned here and signed afterwards with the Play upload key. Post Clock's own code is in
`app/src/main/java/com/williamsfyi/clock/` (`sync/` for Mailflare and the engine, `ui/` for the screens); its hooks
into Clock's engine are marked "Post Clock" in `AlarmStateManager`, `DataModel`, `DeskClock` and `DeskClockApplication`.
