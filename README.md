# Meeting Timer

A personal Android timer for talks and meetings, with an English and Danish interface. This is an independent project. Check timings against your local programme before using it.

**Dansk** · [Kom godt i gang](DANSK.md)

## Using the timer

Choose **Midweek meeting**, select a week, then choose one assignment or the full programme. A local Monday determines the current week. Start after the opening prayer. Use **End part** before the middle song and **Start next** after it. The break stays out of the timed total. The weekend template has a 30-minute public talk and a 60-minute study.

For a talk, enter one section per line with minutes or mm:ss followed by a personal label. The next checkpoint follows the plan automatically. **Mark split** records an actual change. Use **Float** during an active timer to request display over other apps. Drag the small clock to move it. Tap **Open** to return to full screen. Some devices and apps may hide overlays.

## Chairman and conductor

Use **Chairman mode** for a fixed finish time. Set the local end clock and optionally estimate the time still needed for songs, prayer and handovers. Leave the estimate blank to see unallocated time. Counsel already has a separate timer. Enter 0 to skip an item, review the list and select the first item if joining late. Tap **End part** and **Start next** at each handover. The meeting deadline continues while the next speaker’s allowance waits. The final summary compares actual times with the programme.

Midweek options include student assignments, a circuit visit with the concluding review before the service talk, and a local cancellation that can be reversed in the week list. Edits apply to one session unless you select **Save for this week** or **Save weekend defaults** at review. A changed source programme requires a fresh review. Use **Reset local timings** to start over.

For **Study conductor**, enter one group per line and press **Next** at each change. A line like `*2 4–6` gives those paragraphs twice the weight of an ordinary group. A line like `@6 Video` reserves six minutes inside the total. The remaining discussion adapts to actual progress. To start with an assignment’s duration, select it and use **Plan groups or videos**.

Drag the floating clock to either edge. **Lock** prevents a stray tap or drag. Unlock it to pause, mark or undo a split, or tap **Open** to return to the full controls. **Updates and warnings** sets the amber warning time for both displays. Overtime stays red. On supported devices you can turn on vibration for a short pulse at the warning and two at zero. It starts off.

**Tap the digits to pause and tap again to resume**, in either view. Pauses survive switching displays and rotation. The chairman’s meeting deadline continues. A handover still waits for **Start next**. In wide landscape mode the timer and controls appear side by side.

## Talk library

**Import PDF or text** reads up to 20 local, unlocked text PDFs or UTF-8 text files at a time. Each file can have up to 8 MiB, 40 PDF pages and 100 sections. Check headings with explicit durations such as `Introduction (4 min.)` or `Indledning (4 min.)`. Correct missing or extra timings before saving. Scanned images need manual entry. The app keeps the approved timing plan on the device. It does not upload the document.

During a multi-section talk, **Finish by** previews a revised timeline for the current session. Choose a local end time and protect sections such as the conclusion. Confirm before applying. The saved plan stays unchanged. The calculation uses planned checkpoints and marked splits. Pausing afterwards shifts the projected end.

Save plans by name or number. Add optional language, edition and variant keywords for searching. Enter section durations or cumulative checkpoints. **Rescale a copy** lets you protect sections such as the conclusion while the other durations adjust to the exact target. Review the copy before saving it under a new name. **Rehearsals** shows the last 20 sessions for each saved plan and lets you clear them.

Use **Export library** or **Export plan** to save a JSON file in a location you choose. **Import JSON** previews the plans and skips existing names. The file contains labels, catalogue details and timings. Only import files you trust. For a batch, use the exported format with up to 500 plans, 5,000 sections and 512 KiB. A minimal example is
```json
{"format":"meeting-timer-plans-v1","plans":[{"name":"Example","catalogue":"EN","meeting":false,"parts":[["Opening",180],["Main",1440],["Close",180]]}]}
```
Durations in the file are seconds. The library starts empty. No published talk outlines are included.

## Schedule and privacy

Version 0.3.1 includes 26 consecutive weeks beginning 2 November 2026 and ending 2 May 2027. The week of 22 March has no midweek meeting. A missing week is shown separately. Check local changes such as circuit visits yourself.

The home screen uses saved data immediately. It checks the [public feed](https://raw.githubusercontent.com/samcaesar-ai/meeting-timer/main/feed/v1/feed.json) and GitHub releases for the installed edition when the last successful check is over a day old. When the current Monday is missing, opening the app can recheck after 15 minutes. A confirmed no-meeting week counts as covered. Disable automatic checks or check manually in **Updates and warnings**. From 0.3.3, tap **Update to** and the version number. If Android asks, allow installs from Meeting Timer and return to the app. It downloads the APK into its private cache, checks the package ID, version and signing certificate, then opens the Android installer for confirmation. You can cancel the download. On 0.3.1 and 0.3.2, open the browser download once to install 0.3.3. Earlier personal installations need the file ending in **update.apk** from GitHub. The trial installs separately. Keep your existing installation to preserve local plans. **Refresh** checks on demand. **Import file** accepts a valid JSON schedule from a trusted source. An import can supersede online data until the published revision catches up. Existing sessions keep their original plan.

The public host receives ordinary HTTPS request information including the IP address. No talk notes, split times, congregation data or account details are sent by the app. Plans stay on the device unless exported. Rehearsals are stored locally and excluded from exports. The last ten meeting reports stay on the device and can be cleared from **Meeting reports**. No publication files or audio are bundled.

## Maintaining the feed

Edit the reviewed numeric rows in [weeks.csv](feed/weeks.csv). This generator is offline and does not fetch publications. Each row is a Monday, ministry assignments and living section minutes. Use c for conversation, f for follow-up, m for disciple-making, t for student talk, e for explaining beliefs, d for discussion and h for chairman. The number is minutes. For example, `c3 f4 d5` has two counsel cues. A confirmed cancellation uses `none` and a blank last column. Never infer one from missing data.

Run `python3 feed/generate.py 2` from the repository root for the next revision after 1. Increment the revision whenever content changes. Review the diff and any duration warnings. The 84-minute and 86-minute weeks of 1 March and 12 April 2027 were checked separately. The generator supplies standard opening, first three parts, study and closing timings. A future change to these requires reviewing both generator and app. The app adds one minute after each counsel flag. A zero-second break is a manual transition.

Run `python3 -m unittest discover -s feed`. Commit the CSV and generated file together. Check the public response against the file after pushing main. Preserve existing dates, including when rolling back a change using a higher revision. Before reaching 156 weeks plan a schema migration for rolling coverage.

## Android build

Use JDK 17, Android SDK 36 and build tools 36.0.0. From android/ run `./gradlew assembleDebug testDebugUnitTest lintDebug`. Set CHECK_MEETING_FEED=yes and rerun tests with `--rerun-tasks` for the optional live integration check. Android 10 or newer is required.

The debug application is for development. The trial uses a separate application ID ending in .trial. Run `./gradlew assembleRelease` and sign the unsigned APK with a private Android signing key. Updates require the same application ID and key. Keep keys and passwords outside source control.

For the original installation, run `./gradlew assemblePersonal` on the original signing machine. This disables debugging while retaining the existing local debug signing identity for compatibility. Preserve that key privately. A different computer’s default key cannot update those installations.

For both editions, increase the Android version code and version name. Publish a GitHub release or pre-release tagged `vX.Y.Z` with both signed files, `Meeting-Timer-X.Y.Z-update.apk` (personal) and `Meeting-Timer-X.Y.Z-trial.apk` (trial). Compare each package ID and signing certificate with its previous APK before publishing and check the downloaded files against the originals afterwards. Each edition selects the newest matching uploaded asset among the last 20 releases.
