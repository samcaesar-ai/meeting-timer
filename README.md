# Meeting Timer

A personal Android timer for talks and meetings, with an English and Danish interface. This is an independent project. Check timings against your local programme before using it.

**Dansk** · [Kom godt i gang](DANSK.md)

## Using the timer

Choose **Midweek meeting**, select a week, then choose one assignment or the full programme. A local Monday determines the current week. Start after the opening prayer. Use **End part** before the middle song and **Start next** after it. The break stays out of the timed total. The weekend template has a 30-minute public talk and a 60-minute study.

For a talk, enter one section per line with minutes or mm:ss followed by a personal label. The next checkpoint follows the plan automatically. **Mark split** records an actual change. Use **Float** during an active timer to request display over other apps. Drag the small clock to move it and tap to return. Some devices and apps may hide overlays.

## Schedule and privacy

Version 0.2.0 includes 26 consecutive weeks beginning 2 November 2026 and ending 2 May 2027. The week of 22 March has no midweek meeting. A missing week is shown separately. Check local changes such as circuit visits yourself.

When the midweek selector opens, it uses saved data immediately and checks the [public feed](https://raw.githubusercontent.com/samcaesar-ai/meeting-timer/main/feed/v1/feed.json) if the last successful check is over a day old. **Refresh** checks on demand. **Import file** accepts a valid JSON schedule from a trusted source. An import can supersede online data until the published revision catches up. Existing sessions keep their original plan.

The public host receives ordinary HTTPS request information including the IP address. No talk notes, split times, congregation data or account details are sent by the app. Plans stay on the device. Session summaries are temporary. No publication files or audio are bundled.

## Maintaining the feed

Edit the reviewed numeric rows in [weeks.csv](feed/weeks.csv). This generator is offline and does not fetch publications. Each row is a Monday, ministry assignments and living section minutes. Use c for conversation, f for follow-up, m for disciple-making, t for student talk, e for explaining beliefs, d for discussion and h for chairman. The number is minutes. For example, `c3 f4 d5` has two counsel cues. A confirmed cancellation uses `none` and a blank last column. Never infer one from missing data.

Run `python3 feed/generate.py 2` from the repository root for the next revision after 1. Increment the revision whenever content changes. Review the diff and any duration warnings. The 84-minute and 86-minute weeks of 1 March and 12 April 2027 were checked separately. The generator supplies standard opening, first three parts, study and closing timings. A future change to these requires reviewing both generator and app. The app adds one minute after each counsel flag. A zero-second break is a manual transition.

Run `python3 -m unittest discover -s feed`. Commit the CSV and generated file together. Check the public response against the file after pushing main. Preserve existing dates, including when rolling back a change using a higher revision. Before reaching 156 weeks plan a schema migration for rolling coverage.

## Android build

Use JDK 17, Android SDK 36 and build tools 36.0.0. From android/ run `./gradlew assembleDebug testDebugUnitTest lintDebug`. Set CHECK_MEETING_FEED=yes and rerun tests with `--rerun-tasks` for the optional live integration check. Android 10 or newer is required.

The debug application is for development. The trial uses a separate application ID ending in .trial. Run `./gradlew assembleRelease` and sign the unsigned APK with a private Android signing key. Updates require the same application ID and key. Keep keys and passwords outside source control.
