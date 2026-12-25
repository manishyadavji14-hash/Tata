# Livechart: handoff notes

Read this before changing anything. It covers the standing rules, how to build and release, how the code is laid out, what was decided and why, and what was built last.

Latest release: **4.12.2** (versionCode 32), 25 Dec 2026 (see "4.12.2" below). Backlog empty. 4.6 built six features and 4.7 built sixteen more (see "Built in 4.6" and "Built in 4.7" below). The backlog is empty.

## Rules that always apply

1. **The user only has a phone.** No terminal, no file access, no Android Studio. Every reply that ships an APK starts with the direct download link, then the SHA-256 and the size in bytes:
   `https://github.com/manishyadavji14-hash/Tata/raw/livechart/dist/livechart.apk`
   Never point them at CI artifacts, the Actions tab or file paths.
2. **Branch `livechart` only.** The app lives on branch `livechart` of `manishyadavji14-hash/Tata`. `main` and the other branches hold unrelated apps (a music player on `main`, `abhyas-cbt`). Commit and push straight to `livechart`. Don't open pull requests into `main` and don't merge.
3. **Keep the signing key.** Release builds are signed with `signing/livechart.jks`. Since 4.12 the passwords are not in the repo: put them in `signing/keystore.properties` (git-ignored; keys `storePassword`, `keyPassword`, `keyAlias`) or in the env vars `LIVECHART_STORE_PASSWORD`, `LIVECHART_KEY_PASSWORD`, `LIVECHART_KEY_ALIAS`. Ask the user for the password (it is unchanged). Without it the release build is unsigned and the certificate check in the release checklist fails: do not ship that. With any other key Android refuses the update, and the user would have to uninstall and lose their saved data (Settings → Backup can save it first). The repo is public and the old passwords are in git history, so before any public store release use a new key with Play App Signing.
4. **Bump the version** (`versionCode` and `versionName` in `app/build.gradle.kts`) for every APK.
5. **Design is the agent's call.** The user said "I leave on you" for UI decisions. When they send mockup images, follow the images.
6. **English and Hindi.** Every new user-facing string needs a Hindi entry in `ui/Lang.kt` (see Pitfalls).
7. **Nothing can be tested against the real services here.** IRCTC and NTES block the sandbox's IP addresses (HTTP 403 or timeouts), and there is no device. Check logic with temporary JVM unit tests on sample JSON, and tell the user plainly what can only be checked on their phone.
8. **No tests in the repo** unless the user asks. Temporary tests are deleted before committing (recipe below).

## What the app does

Android app in Kotlin with Jetpack Compose and Material 3. Package `com.livechart.app`, minSdk 26, compile and target SDK 35.

- **Vacant seats for one train:** reads the public IRCTC chart once it is prepared and finds berths free for the user's stretch, including berths held under quotas such as TTE (only visible in the full coach charts). If no berth covers the whole trip, it plans seat changes (same coach, same class or any class). Tabs: Overview, Paths and All Seats (with a coach strip).
- **All-trains check:** trains between two stations with each train's free berths, sorting (departure, arrival, duration, most seats, train type) and a comfort choice (classes, the six berth positions, whole way only).
- **Saved charts (4.5):** a chart read once is kept on the phone and shown at once next time. IRCTC is only asked whether a newer chart exists.
- **Live:** live running status (NTES), live station board, recently viewed trains with their live summary, station alarms (by time or GPS, they work with the screen off), train map (osmdroid) with same-route trains, home-screen widget.
- **Find trains:** IRCTC website search merged with NTES, nearby stations, fares, running days.
- **PNR status:** the user types the answer to the site's captcha. Results can be saved to Trips or opened in the seat finder.
- **Assistant:** offline MediaPipe model or the user's own API key. Knows the app's screens and the last chart.
- **Background (about every 15 minutes):** "Chart prepared" alerts, station alarms, journey reminders, new special trains, cancellations and diversions of followed trains.
- Also: deboarding chart, speedometer, Hindi, light theme by default (Settings → Theme: Light, Dark, Same as phone).

## Build in a fresh sandbox

```bash
# JDK 21 (mise is installed in the sandbox)
mise install java@corretto-21          # skip if already installed
export JAVA_HOME=$(mise where java@corretto-21)
export SDK=/projects/sandbox/.android-sdk
export GRADLE_USER_HOME=/projects/sandbox/.gradle-home ANDROID_USER_HOME=/projects/sandbox/.android-home

# Android command-line tools 19.0, then platform 35 and build-tools 35.0.0
mkdir -p $SDK/cmdline-tools && cd /tmp
curl -sSLO https://dl.google.com/android/repository/commandlinetools-linux-13114758_latest.zip
unzip -q commandlinetools-linux-13114758_latest.zip && mv cmdline-tools $SDK/cmdline-tools/latest
yes | $SDK/cmdline-tools/latest/bin/sdkmanager --sdk_root=$SDK --licenses > /dev/null
$SDK/cmdline-tools/latest/bin/sdkmanager --sdk_root=$SDK "platforms;android-35" "build-tools;35.0.0"

# Then, in the repo folder:
echo "sdk.dir=$SDK" > local.properties   # git-ignored
printf "storePassword=<ask the user>\nkeyPassword=<ask the user>\nkeyAlias=livechart\n" > signing/keystore.properties   # git-ignored
./gradlew assembleRelease --no-daemon -q
```

Gradle 8.14 (wrapper), Android Gradle Plugin 8.7.3, Kotlin 2.0.21. The first build downloads Gradle and every dependency, so give it a long timeout (10+ minutes).

Fast compile check while working: `./gradlew compileReleaseKotlin --no-daemon -q 2>&1 | grep -E "^e:"`

## Release checklist

1. Bump `versionCode` and `versionName` in `app/build.gradle.kts`.
2. `./gradlew assembleRelease --no-daemon -q`
3. `cp app/build/outputs/apk/release/app-release.apk dist/livechart.apk`
3b. Update `dist/version.json` (versionCode, versionName, sha256, size, up to 3 short notes). The app reads it to show "Livechart X is ready" on Home and in About, so a release without it is never announced in the app.
4. Check the APK:
   - `$SDK/build-tools/35.0.0/aapt2 dump badging dist/livechart.apk | grep ^package` shows the new version.
   - `$SDK/build-tools/35.0.0/apksigner verify --print-certs dist/livechart.apk` shows certificate SHA-256 `b40d58c8621c369c8a40b6f30ee87812b9ca6b9fd4b587dcf22fd892926b102c`. Any other value means the wrong key: don't ship it.
   - `sha256sum dist/livechart.apk` and `stat -c %s dist/livechart.apk` give the hash and size for the reply.
5. Commit and push: `git add app dist && git commit -m "4.6: <what changed, in plain words>" && git push origin livechart`
6. Confirm the link serves the new file: `curl -sSL -o /tmp/dl.apk https://github.com/manishyadavji14-hash/Tata/raw/livechart/dist/livechart.apk && sha256sum /tmp/dl.apk`. The branch link is cached for up to 5 minutes (`max-age=300`), so retry until the hash matches. The commit link `https://github.com/manishyadavji14-hash/Tata/raw/<commit>/dist/livechart.apk` serves the new file at once.
7. Reply with the link first, then SHA-256 and size, then what changed and what could not be tested.

## Temporary unit tests

`android.jar` only contains stubs for `org.json`, so JVM tests need the real library.

1. After bumping the version, back up the build file: `cp app/build.gradle.kts /tmp/build.gradle.kts.bak`
2. Add these lines after `implementation("androidx.work:work-runtime-ktx:2.10.0")`:
   ```
   testImplementation("junit:junit:4.13.2")
   testImplementation("org.json:json:20240303")
   ```
3. Put tests in `app/src/test/java/com/livechart/app/`. Print results with a marker such as `println("RES ...")`.
4. `./gradlew testReleaseUnitTest --no-daemon -i > /tmp/test.log; grep "RES " /tmp/test.log`
5. Before committing: `rm -rf app/src/test && cp /tmp/build.gradle.kts.bak app/build.gradle.kts`

## Code map

Everything is under `app/src/main/java/com/livechart/app/`.

| Area | Files |
|---|---|
| Entry and navigation | `MainActivity.kt` (notification taps: extra `open` = `chart`, `live`, `seats`, `specials`), `ui/MainViewModel.kt` (tabs and routes, including `Route.Chart`), `ui/AppRoot.kt` (`TopStyle`, `ScanBanner`, `ChartRoute`) |
| Design | `ui/DesignKit.kt` (`Brand` colours, `GradientTopBar`, `PrimaryCta`, `ChoicePill`, `OutlinePill`, light and dark themes), `ui/Components.kt`, `ui/DateUi.kt` (Yesterday, Today, Tomorrow and calendar) |
| One train's chart | `ui/AppViewModel.kt` (saved-first `fetch`, `scan`, `readAllClasses`, `retryFailed`, `source`, auto refresh), `ui/ChartEngine.kt` (`read`, `merge`, `vacancies`, `freeRows`, `stationIndex`, `PER_CALL_MS`), `ui/ChartCache.kt` (`SavedChart`, `ChartCache`, `clock`), `ui/LoadingScreen.kt`, `ui/JourneyScreen.kt`, `ui/JourneyParts.kt` (`SourceCard`, All Seats with comfort chips), `ui/SeatUi.kt` (`TrainRake`), `ui/CoachLayout.kt` (`rakeFrom`, `CoachLayoutDialog`), `ui/ChartFacts.kt` |
| Seat planning | `domain/Planner.kt` (`bestPlan`, `planOptions`, `fullJourneySeats`), `domain/Journey.kt` (`paths`, `byCoach`, `touches`) |
| All-trains check | `ui/AllTrainsSeats.kt` (`AllSeatsViewModel` with a 2-train queue, `SeatSort`, `hitsOf`, `BerthHit`, `TrainSeats.shownHits`), `ui/Comfort.kt` (`BerthKind`, `ComfortPref`, `ComfortPrefs`, `ComfortCard`) |
| Search | `ui/FindTrains.kt` (also `String.withArgs`), `ui/SearchScreen.kt`, `ui/UniversalSearch.kt`, `ui/Pickers.kt` |
| Live | `ui/LiveTab.kt` (`RecentLiveViewModel`, `RecentLive`), `ui/LiveScreens.kt` (timeline, platform, coach position button), `data/LivePosition.kt`, `ui/RunHistory.kt`, `ui/BoardScreens.kt`, `data/BoardTiming.kt`, `ui/FeatureViewModels.kt` (`Ntes.client`) |
| Map | `ui/MapScreen.kt` (`GestureMapView`), `ui/MapViewModel.kt` (`TrainKind`, same-route trains) |
| PNR and trips | `ui/PnrScreens.kt` (`TripsTab`), `data/PnrClient.kt` |
| Home and settings | `ui/HomeScreen.kt` (`ChartComingCard`, recent trains), `ui/SettingsScreens.kt`, `ui/AlertsUi.kt`, `ui/LocationPrompt.kt` |
| Background and alarms | `work/BackgroundWorker.kt`, `work/AlarmService.kt` (foreground service, types `location|dataSync`), `work/AlarmRingActivity.kt`, `work/Notifier.kt` (`show`, `showOngoing`, `cancel`, `CHANNEL_ALERTS`), `work/LiveWidget.kt`, `ui/AlarmsScreen.kt` |
| Assistant | `ui/Assistant.kt`, `ui/AssistantBrain.kt`, `ui/AiSettings.kt`, `data/LocalLlm.kt`, `data/CloudLlm.kt`, `data/AiMemory.kt` |
| Data | `data/IrctcClient.kt`, `data/WebBridge.kt`, `data/NtesClient.kt`, `data/StationDb.kt` (offline station search by code or name, `nearest`, `MAJOR`), `data/LocalStore.kt`, `data/HistoryStore.kt`, `data/TrainAlerts.kt`, `data/ChartWindow.kt`, `data/PassingTimes.kt`, `data/GpsTrack.kt`, `data/Models.kt`, `data/TimeUtil.kt`, `data/AppState.kt` |
| Background chart reads (4.6) | `work/ChartReader.kt` (`ensure`: saved-first read for the worker, `matching`, `summary`, `berthLines`, `chartKey`) |
| Seat watch (4.6) | `data/LocalStore.kt` (`SeatWatch`, `watches`, `upsertWatch`), `ui/SeatWatchUi.kt` (`SeatWatchDialog`, `WatchCard`, `WatchesSection`), `AppViewModel.addWatch`, `BackgroundWorker.checkWatches` |
| Next journey (4.6) | `ui/NextJourney.kt` (`NextJourneyViewModel`, `NextJourneyCard`), `ui/LiveTab.kt` (`liveSummary`) |
| Coach guide (4.6) | `ui/CoachGuide.kt` (`coachSpot`, `CoachGuideLine`, `CoachGuideCard`, `MiniRake`), `AppViewModel.liveStops` |
| Offline (4.6) | `data/Net.kt` (`Net.online`), `NtesClient.callKept` (saved NTES replies), `ui/OfflineUi.kt` (`OfflineBanner`, `SavedChartsEntry`, `SavedChartsScreen`), `ChartCache.all`, `ChartCheck.Offline` |
| Special trains (4.7) | `ui/SpecialTrains.kt` (`SpecialsViewModel`, `runStateOf`, route + "Currently running" + date filters) |
| About, updates, backup, background mode (4.7) | `ui/AboutUi.kt` (`AboutScreen`, `UpdateBanner`, `BackgroundSettingsCard`, `BackupCard`, `CREATOR`, `WHATS_NEW`), `data/UpdateChecker.kt`, `data/Backup.kt`, `LocalStore.bgMode`, `BackgroundWorker.schedule(changed)` / `somethingSoon` |
| Chart insights (4.7) | `ui/ChartInsights.kt` (`ChartInsights` on Overview: Show the TTE `TteDialog`, `ChartChangeCard`, `UpgradeCard`, quota line; `QuotaNote` on the berth sheet), `AppViewModel.fareDifference`, `BackgroundWorker.checkChart2`, `ChartReader.diff` |
| Journey day (4.7) | `work/JourneyDay.kt` (`current`, `update`; runs in `AlarmService` every 2 min, worker fallback), platform-change alert |
| Quick actions (4.7) | `ui/JourneyActions.kt` (Wake me, Tatkal, Share), `work/TatkalReminder.kt` (`Tatkal`, `TatkalReceiver`, AlarmManager), `MainViewModel.wakeMe`, `data/DelayStats.kt` |
| One change (4.7) | `ui/OneChange.kt` (`OneChangePlan`, `OneChangeViewModel`, `OneChangeScreen`, `Route.OneChange`), entry card in `AllTrainsSeats.kt` |
| Strings | `ui/Lang.kt` |

## Data sources

- **IRCTC online charts** (`https://www.irctc.co.in/online-charts/` uses the same calls): `trainComposition`, `vacantBerth` (per class), `coachComposition` (per coach). `IrctcClient` sends them with OkHttp. If the call is blocked or fails it switches to `WebBridge`, a hidden WebView of the official page that runs `fetch()` from inside it. IRCTC only answers Indian networks.
- **IRCTC schedule** `trnscheduleenquiry/{train}`: saved in `filesDir/schedules` for 3 days; the saved copy is also used when IRCTC fails.
- **IRCTC train list** `trainList`: saved in `filesDir/train_list.txt` for 20 hours. New special trains are spotted from it.
- **IRCTC website search** for Find trains (`altAvlEnq/TC`, `avlFarenquiry`): never confirmed from the sandbox.
- **NTES** `https://enquiry.indianrail.gov.in/crisns/AppServAnd` (encrypted app API): live status, station board, trains between, train notices. Each stop carries `platform`, `coachPosition` and `coachClasses`.
- **PNR** on `indianrail.gov.in`: a small arithmetic captcha that the user answers.
- Request limits: OkHttp call timeout 35 s; up to 4 attempts with 1.5, 3 and 6 s waits (`IrctcClient.send`); one coach or class can hold a scan for at most 60 s (`ChartEngine.PER_CALL_MS`). Every scan can be cancelled.

## What's saved on the phone

| What | Where | Kept |
|---|---|---|
| Charts | `filesDir/charts/<train>_<date>_<board>.json` (`ChartCache`) | until the train reaches the user's station + 6 h; also 2 days back, at most 60 files |
| Schedules | `filesDir/schedules/<train>.json` | 3 days (stale copy used on failure) |
| Train list | `filesDir/train_list.txt` | 20 hours |
| Train notices | prefs `train_alerts` (`TrainAlerts`) | 3 hours |
| Journeys, trips, routes, alarms, favourites, searches, settings | prefs `livechart_store` (`LocalStore`) | until removed; only the last 12 journeys |
| Chart snapshots (what changed between refreshes) | `filesDir/chart_history` (`HistoryStore`) | |
| Comfort choice | prefs `comfort` (`ComfortPrefs.load`, `update`) | until changed |
| Live status, station boards, train instances, full routes (NTES) | `filesDir/ntes/<md5 of query>.json` (`NtesClient.callKept`) | 3 days, at most 150 files |
| Seat watches | prefs `livechart_store`, key `watches` | until removed; at most 20 |
| Tatkal reminders | prefs `livechart_store`, key `tatkal` (re-armed when the app opens) | past ones dropped |
| Journey day state (last platform, delay, done) | prefs `journey_day` | |
| Usual delay per train and station | prefs `delay_stats` | 20 hours |
| Last update check | prefs `updates` | 6 hours |
| One-off flags (PNR follow-up sent) | prefs `livechart_store`, keys `flag:pnrchart:<pnr>|<date>` | |

## Decisions to keep

- **Saved charts.** Saved per train, boarding date and boarding station. A saved chart is shown at once; then one `composition` request (at most every 3 minutes, `ChartCache.CHECK_GAP_MS`) asks whether a newer chart exists, and the whole chart is read again only if it does. The old chart stays on screen until the new one is loaded. A chart is final when chart 2 is out and IRCTC names no later charting station (`SavedChart.final`); final charts are not checked again. "Rescan" reads everything again anyway. Only the latest chart is saved (an older chart picked by hand is not). Data from two different charts is never mixed (`ChartCache.sameChart`, `fillGaps`, `ChartEngine.merge`).
- **Home "Find vacant seats"** opens the all-trains list without checking every train (`autoCheck = false`). The user picks comfort and the train first: they said people know their train, and checking every train was slow. The Find trains bottom bar, the assistant and universal search still check automatically.
- **Comfort classes** limit which coaches the all-trains check reads, to make it faster. A single-train check reads every class. A saved chart with only some classes shows "Read all classes".
- **Navigation.** Open one train's chart from a list or from live status with `chart.prefill(train, from, to, date, cls, autoSearch = true)` and then `nav.open(Route.Chart)`, so Back returns there. `nav.goTab(Tab.Seats)` clears the back stack; notifications and the PNR result use it.
- **Map.** Data loads 2 s after the fingers lift (it lagged while panning). Markers are coloured by train type with a delay dot.
- **Background chart reads (4.6).** The worker reads charts with `ChartReader.ensure`, which uses the saved chart when it is still the newest, reads only missing classes when it is the same chart, and otherwise reads and saves the new chart. The worker has an 8-minute budget and each read at most 5 minutes (`BUDGET_MS`, `ONE_READ_MS`). No `setForeground`. If a read fails, the plain notification is sent. Whether `WebBridge` works from the worker has still not been seen on a phone.
- **Seat watch.** A watch created from a chart on screen counts the berths that already match as reported, so only berths that free up in a later chart are notified. A watch created from the search form (chart not out) reports everything in the first chart. The worker skips a watch when `chartKey` (chart times + charting station) is unchanged, so a run costs one `composition` request per watch. `BackgroundWorker.runNow` runs the worker once soon after a watch is set.
- **PNR follow-up.** No captcha solver (the user was told). The worker only notifies once per PNR and date (`flag:pnrchart:…`), and reads the ticket's class so the notification gives a count. The PNR screen shows `StillWaitingCard` when the chart is prepared and a passenger is still RAC or WL.
- **Offline.** Screens check `Net.online` first. NTES live status, instances, full route and station boards go through `callKept` (only from the live screen, the recent-train cards, the next-journey card and the station board; the map, alarms and widget still use live data only). A saved reply carries `savedAt`, and screens show `OfflineBanner` ("Offline · saved 10:42 AM"). `IrctcClient.schedule` returns the saved route at once when offline. A saved chart opened offline shows `ChartCheck.Offline`; Rescan offline shows an error at once instead of retrying.
- **Coach guide.** Order of sources: NTES coach order at that station (turned round if the engine is listed last), then IRCTC `positionFromEngine`, then class order marked as a guess. Position counts vehicles behind the engine (SLR and GEN count). The platform is the NTES platform at that stop.

## Pitfalls

- `t("...")` is `@Composable`. Inside `onClick` lambdas, coroutines and view models, read `val hi = LocalHindi.current` during composition and call `Lang.t(hi, "...")`. Outside the UI use `store.language == "hi"`.
- `Lang.kt`: the `HI` map is keyed by the English text. Add new pairs at the end of `HI`, just before the closing `)` of its `mapOf`. Search for the key first: in `mapOf` a duplicate key silently replaces the earlier one. `AI_HELP`, `AI_INTRO` and `CHART_INFO` are in both `EN` and `HI` on purpose. For values in text use `"{0}"` and `.withArgs(...)` (`FindTrains.kt`).
- Kotlin: `break` and `continue` don't work inside `forEach` lambdas (use a `for` loop). A function called `setFoo()` next to a property `var foo` fails with a JVM declaration clash.
- `IrctcClient` switches to `WebBridge` for good (for that client object) after the first blocked or failed call. Offline, a request takes a while to fail (4 attempts plus the WebView), so check the network first when there is a saved copy to show.
- Only touch `dist/livechart.apk` when shipping a release.

## Built in 4.6

1. **Chart read for "Alert me" journeys.** When the chart is out, the worker reads it (comfort classes only, if chosen), saves it and the notification says what is free, e.g. "Your comfort: 5 free on your stretch · 4 the whole way · 3 lower · 3A 4, SL 1" plus the first three berths. Opening it shows the saved chart at once.
2. **Seat watch.** "Seat watch" card on the chart's Overview tab and a button on the Seats search form. The dialog uses `ComfortPicker` (classes, berth positions, whole way only). Watches are listed in Trips with pause and remove, and stop when the train leaves the boarding station.
3. **My next journey card** at the top of Home's lower section (above Chart coming up): when it leaves, live headline and delay, platform and expected time at the boarding station, chart status with seat counts from the saved chart, PNR and status, the passenger's coach from a confirmed PNR, and buttons Live status, Seats, Coach.
4. **PNR follow-up.** Notification "Chart is out, check your PNR" for saved trips whose last status is RAC or WL; tapping opens the PNR tab with the number filled in and a fresh captcha (`open=pnr`). If still RAC or WL, the result shows the free berths in that class with one tap to see them.
5. **Coach position guide.** "B2 · 5th from the engine · Platform 3 at CNB" on the berth sheet (with a small train strip and the warning) and under every seat in Paths (platform at the station where that seat starts).
6. **Offline view.** Saved charts list (Home card and Seats search form), saved live status, recent-train cards and station boards, each marked "Offline · saved <time>".

Checked with temporary JVM tests on sample data: berth counts and the notification text (English and Hindi), comfort filtering, RAC/WL detection, coach from a PNR status, and coach position from NTES strings (engine first, engine last, IRCTC positions, guess). Not checked (needs the phone on an Indian network): the worker reading charts in the background, notifications, the next-journey card with real NTES data, and offline behaviour.

## Built in 4.7

The user asked for their two ideas plus all fourteen suggested ones.

1. **Special trains on a route** (user's idea). "On my route" (default, starts from the user's journey) lists NTES trains between the two stations that are specials, with times. "Currently running" tick: NTES runs per train (`runStateOf`: running now, starts today or tomorrow, or ran in the last 2 days). "Runs on <date>" tick: IRCTC booking search for that date, falling back to weekly days from the route (marked as such). "All specials" keeps the full list; the running tick there works only on lists of 60 or fewer (search or type first), to avoid 2,300 requests.
2. **About** (user's idea): Settings → About Livechart. Creator Maneesh Yadav (`CREATOR`), version, update check, what's new (`WHATS_NEW`), data sources, disclaimer, share.
3. **Update notice**: `dist/version.json`, checked every 6 hours; Home banner with the download link; About has "Check for updates".
4. **Chart 2 alert**: after the chart-1 alert, the worker polls until chart 2 is out, reads it and notifies "N berths freed, M taken since chart 1" plus the new ones (`RecentJourney.chart2`). Overview shows the same comparison from chart snapshots (`ChartChangeCard`); background reads now save snapshots too.
5. **Platform change alert** and 6. **Journey day notification**: from 4 h before the scheduled departure until the train leaves the boarding station, `AlarmService` shows where the train is, arrival, delay, platform and where to stand (coach from a confirmed PNR). The service may not start from the background on Android 12+, so the worker keeps the same notification every 15 min when the service is not running. Setting: Settings → Background → Journey day notification.
7. **Tatkal reminder**: 5 min before 10:00 (AC) or 11:00 (SL/2S) on the day before the train leaves its first station; AlarmManager exact if allowed, else inexact; tapping opens irctc.co.in. Reminders are re-armed when the app opens (phone restarts clear alarms).
8. **Show the TTE**: full-screen white card, big berth numbers, request line in English and Hindi, share.
9. **Upgrade tip**: when the ticket class (or a single comfort class) has nothing free the whole way but a higher class has, with the fare difference from IRCTC's fare enquiry when it answers.
10. **Quota berths**: count on Overview and a note on the berth sheet (non-GN quotas of free segments).
11. **Usually late**: average delay at the boarding station over the last 7 runs, on the next-journey card.
12. **Wake me** and 13. **Share journey**: quick actions on the next-journey card and on upcoming seat searches in Trips (with Tatkal).
14. **One change**: junctions from the direct trains' routes and from the map (detour at most 30%), NTES trains to and from each junction, a 30 min to 8 h change, running days checked from routes, at most 4 per junction.
15. **Backup and restore**: Settings → Backup (Android file picker, so Drive works). Prefs files `livechart_store`, `comfort`, `livechart`, `all_seats`, `train_alerts` (specials only). Restore overwrites keys in the file, keeps others.
16. **Background checks**: Every 15 min, Battery saver (hourly) or Only near a journey (`somethingSoon`).

Checked with temporary JVM tests: run status from NTES runs, connection timing (30 min minimum, next-day departures, 8 h maximum, same train excluded), Tatkal times, delay summary, held quotas, update file parsing, backup summary, chart comparison. Not checked (needs the phone): everything that calls IRCTC or NTES, notifications, the journey-day service, Tatkal alarm timing, the file picker.

## 4.7.1: map clean-up

User feedback: map panels covered the map and could not be folded. Now in `MapScreen.kt`: the filter and layer toggles fold into one pill ("All trains · Normal + Rail lines"), opened on tap and closed after any choice; the same-route card is a one-line `SameRouteChip`; the train card is compact by default (`full` / tap to expand); the legend is behind an ⓘ button (`MapLegend`), with a one-line OSM credit kept on screen. Touching the map closes every open panel and shrinks the card.

## 4.8: clean, smooth, fast UI (ideas 1-5 and 7-9; 6, the separate AI download, was not wanted)

- `ui/UiKit.kt`: `FoldCard`, `rememberFold(key)` (open state kept in prefs `ui`), `SkeletonBox`, `SkeletonCards`, `SkeletonRows`.
- Folding: all-trains search form folds to "CNB → NDLS · Today · Any time" after Find trains; `ChartStatusCard` is one line until tapped (SourceCard still shows when a newer chart is loading, a check failed, offline, or only some classes were read); Home's Chart coming up, Saved charts and Recent stations sit in one "More" `FoldCard`; Settings → Background and Backup fold.
- Bottom sheets: all-trains berth details (`BerthHitDialog`) and live-status stop actions are `ModalBottomSheet`s.
- Placeholders instead of spinners: live status, station board, all-trains list, special trains on a route.
- Map: only trains within the view (+30%) are drawn; below zoom 8, groups of 3+ nearby trains become a count bubble (`clusterIcon`), tap zooms in. Selected, favourites and the same-route view are never grouped.
- Buttons: one orange `PrimaryCta` for the main action (Seats search, Check PNR, berth sheet); secondary actions outlined (Save as my route, Show the TTE, PNR Find vacant seats).
- Text size: Settings → Text size (Normal 1.0, Large 1.15, Extra large 1.3) multiplies the font scale in `MainActivity` (`LocalStore.textScale`).
- Transitions: `AppRoot` wraps screens in `AnimatedContent` (fade + 10% slide, direction by stack depth) and tabs in `Crossfade`.

## 4.8.1: saved charts clean themselves up, recent trains on Home

- `ChartCache.journeyEnd` = scheduled arrival at the user's destination (from the seat search or seat watch, `destFor` in `OfflineUi.kt`; else the train's last station) on that run, plus `LATE_MARGIN_H` (6 h). `ChartCache.pruneFinished` deletes charts past that time. It runs when Saved charts opens, when Home counts saved charts, and in every worker run. The old 2-day / 60-file limit still applies on top.
- Saved charts: each row says when it will be deleted; long press opens a bottom sheet with Delete; the top bar has Delete all (with a confirmation). `ChartCache.remove`, `removeAll`.
- Home: `RecentTrainShortcuts` (2×2 tiles above the planner) with the last 4 trains from viewed trains and seat searches, live delay (`RecentLiveViewModel`), a Seats icon for upcoming journeys, tap for live status, long press removes a viewed train. "See all" goes to the Live tab. The old horizontal "Recently viewed trains" row on Home was replaced by these tiles; the full list is in the Live tab.

## 4.9: station layout, map search, map key, follow, swipe up

- **Station layout** (`data/StationLayout.kt`, `ui/StationLayoutScreen.kt`, `Route.StationLayout(code, name, platform)`): one Overpass API query (overpass-api.de, mirror overpass.kumi.systems) around the station (700 m for platforms and entrances, 450 m for paths and facilities), cached in `filesDir/layouts/<code>.json` for 30 days (stale copy used offline). Draws platforms (labelled from `ref`/`local_ref`/name), foot overbridges, subways, stairs, lifts, escalators, gates (shop doors tagged only `entrance` are dropped unless within 40 m of the station building or 60 m of a platform) and facilities. "Find my way": Dijkstra over footways, bridges, stairs and platforms, densified every 8 m, ways joined within 12 m; a platform is a set of start or goal points. Opened from Home (Station layout tile, services now 3 per row), the station board top bar, a stop in live status (with its platform), and the next-journey quick actions (with the train's platform). Data quality depends on OSM; the screen says so and says when a station is not mapped.
- **Map**: search bar (trains on the map, every train by number or name via `MapViewModel.track`, which loads a train that is not in view and keeps it shown; stations), map key with the eight `MapCategory` groups, counts, tick to hide (`hidden`, `counts`), Follow (centres on the train and turns the map to its direction; touching the map stops it), swipe up on the train card opens live status, card shows the next 4 stops.
- **Not built: 3D.** osmdroid only draws flat maps. A tilted 3D map needs MapLibre with vector tiles (for example OpenFreeMap, no key); a 3D train like RailRadar's chase view needs a 3D engine (SceneView/Filament) and models. Both are large changes; told to the user as a possible next step.

## 4.9.1: many more trains on the map

Why the map had ~130 trains: there is no "all running trains" feed without a server (RailRadar runs its own backend). The map found trains by reading at most 9 station boards in view and then one live status per train (max 45-70 per scan). Now: up to 45 boards at country zoom (8×8 grid of junctions), 20 at state zoom, 14 close up; every train on those boards is placed straight from the board (`MapViewModel.placeFromBoard`: at the station, or along a straight line from the source / towards the destination at ~55 km/h, max 120 km; `MapTrain.approx`, drawn lighter). Live status is still read for up to 45-70 trains per scan, and for any approx train when tapped (`vm.track`); exact positions replace approx ones. Sightings older than 20 min are dropped. Requests per scan: about 45 boards + 45 statuses, versus 9 + 45 before.

## 4.9.2: stability fixes (from an outside code review)

- `AlarmService`: `onTimeout(startId)` / `onTimeout(startId, type)` stop the service (Android 15's 6 h/day dataSync cap) and post "Station alarm paused by Android". `startForeground` is called once (`inForeground`); later updates use `notify`. If it fails, the service stops at once (no 10 s crash). The location type is used only when the app is on screen and a GPS alarm exists; otherwise dataSync, and on Android 14+ background GPS is skipped (the NTES time check still runs).
- `LiveViewModel` polls only while its screen is started (`setVisible`, lifecycle observer in `LiveStatusScreen`) or while notification tracking is on.
- Cancellation: `data/Safe.kt` adds `safely { }` (runCatching that rethrows cancellation but keeps timeouts as failures) and `rethrowIfCancelled()`. All `runCatching {` calls were replaced by `safely {` and every `catch (e: Exception)` / `Throwable` starts with `e.rethrowIfCancelled()`. **Use `safely`, not `runCatching`, in new code.**
- `WebBridge`: host must be `irctc.co.in` or end in `.irctc.co.in`; `close()` destroys the WebView, and it closes itself after 2 min idle. `IrctcClient`: `bridgeUntil` instead of a permanent `useBridge` (30 min after a 403, 2 min after a network error); `close()`. `BackgroundWorker` uses one client per run and closes it.

## 4.10: delay badges, transfer risk, alarm modes, true black, TalkBack

- `ui/DelayBadge.kt`: `rememberDelayStat` (waits 700 ms on screen before asking, so fast scrolling costs nothing) and `DelayBadge` ("Usually on time" / "Avg +12m"). `DelayStats` now has one shared limit of 4 requests at once and remembers trains with no usable runs for 20 h. Badges on Find trains rows (boarding station), all-trains cards (From station) and One change legs.
- One change: the first train's usual delay at the junction against the layover: red "risky" when avg ≥ layover − 15 min, amber when its worst run was longer than the layover, green "safe" otherwise.
- Alarms: `StationAlarm.gentle` (silent wake-up: soft vibration pulses, screen brightening over 30 s and a pulsing circle in `AlarmRingActivity`, sound at 25% volume after 60 s) and `mode = "prev"` (rings when NTES says the train left the halt before the station, or the position is past it; the minutes-before time check stays as backup).
- Theme `"black"`: `LivechartDark` with pure black backgrounds (`MainActivity`).
- TalkBack: `contentDescription` on rake cars and the engine (`SeatUi`), berths and rake in `CoachLayoutDialog`, `BerthAvatar`, `MiniRake`, delay badges.

## 4.11: offline trip bundle, coach on the station map, journey widgets, image share cards

- **Offline trip** (`ui/TripBundles.kt`, `ui/OfflineTripScreen.kt`, `Route.OfflineTrip`): "💾 Save offline" in the journey quick actions (next-journey card, Trips seat searches). Saves one JSON per trip in `filesDir/trips_offline`: chart summary and up to 12 berths (reads the chart if out and not saved), coach and rake, platform, last live status (also kept by `callKept`), timetable with platforms, usual delay, PNR, and fetches both station layouts (kept 30 days by `StationLayouts`). Deleted 6 h after the scheduled arrival (`endsAt`; pruned by `TripBundles.all`, also in the worker). Listed in Trips.
- **Coach on the station map**: `Route.StationLayout` has `coach`, `coachFrac` (`CoachSpot.fraction()`: place along the train, 0 = engine) and `towards` (next station). `StationLayouts.coachPoint` puts the engine at the platform end nearer `towards` and places the coach over 90% of the platform's length; `accessNear` lists the nearest bridge, subway, stairs, lift and gate. Opened from the berth sheet ("Where on the platform", `CoachGuideCard(onMap)`) and the quick actions. Find my way starts at "Your coach".
- **Widgets** (`work/JourneyWidgets.kt`, `TripWidget`, `ChartWidget`, layouts `widget_trip`/`widget_chart`): next journey (live countdown to departure with a `Chronometer`, platform, coach, delay) and chart countdown (then "Chart N out · X free"). Refreshed by `WidgetWorker` (worker runs, app opens, widget added).
- **Image share cards** (`ui/ShareCards.kt`, FileProvider `${applicationId}.share`, `res/xml/share_paths.xml`): 1080 px PNG with the text as caption, falls back to text. Used by live status Share, Show the TTE share, and Share journey (`journeyCard`).

## 4.12: review fixes and speedometer

From a second outside review; all items done:
- Security: signing passwords out of the build file (see rule 3). `CloudLlm` never stores the key in plain text (old `cloud_ai_plain` is moved to encrypted storage and wiped; `save` returns false and the UI says the key is session-only). `LocalLlm` downloads from a pinned Hugging Face commit and checks SHA-256 `MODEL_SHA256` before first load (result remembered per file); engine create/close under one lock. `UpdateChecker.allowedApk`: HTTPS, github.com / raw.githubusercontent.com, this repo, .apk only; `sha256` parsed. Manifest: `SCHEDULE_EXACT_ALARM`; widget refresh button goes to the non-exported `WidgetRefreshReceiver`.
- Background: worker and widget refresh need `NetworkType.CONNECTED`; `Notifier.show` returns whether it posted and alerts/flags/watches are only marked when it did; no notification permission = nothing marked; `lastDaily` set only after `trainList` succeeds; widget refresh on app open at most every 10 min.
- Alarms: `gentleJob` cancelled on stop; snooze via AlarmManager (`ACTION_SNOOZE_FIRE`, fires only if the alarm is still enabled); MediaPlayer `prepareAsync` and always released; `onDestroy` cancels the ring notification and closes the ring screen; full-screen intent only when `canUseFullScreenIntent()` (Alarms screen asks for it on Android 14+); `AlarmRingActivity` handles `onNewIntent` and removes its handler callbacks. Tatkal dialog asks for exact alarms on Android 12+. "Prev. halt" is disabled for the train's first station.
- Races: `ChartEngine` progress changes run inside the lock (`emit { it.copy(...) }`); retry messages use the per-call `IrctcClient.Retries` coroutine element instead of the shared `onRetry`. Map: no NaN positions when report and ETA are under a second apart; board cap 30; the 2-min refresh runs in `scanJob`. Assistant "Clear chat" disabled while answering. Share cards render on IO and recycle the bitmap. `List.after(code)` for "next station" lookups.
- Data: `parseNtesTime` picks the year nearest the run start (±180 days); `delayMinutes` accepts +/- and 3-digit hours; `cancelledFor` ignores undated heading lines when dated ones exist; backup keeps `known_specials`/`new_specials` and validates the whole file before writing; PNR colours via `pnrColor` (WL/RAC never green); station layouts parsed before caching, error pages rejected, `accessNear` keeps two gates; `writeAtomically` (unique temp + atomic move) for charts, NTES copies, layouts, trip bundles; offline trips read on IO, `TripBundles.version` refreshes the list; NTES call is cancellable, checks HTTP status, uses `NTES_TLS` (TLS 1.2/1.3, modern suites + four static-RSA suites, no TLS 1.0/1.1 or 3DES; not testable from the sandbox), and `safeValue` encodes & = # % in query values; `DelayStats` tolerates bad cache values.
- Polish: 7 duplicate Hindi keys removed; `liveSummary(s, hi)` and share card labels translated (`Lang.hindiNow`); scan banner 16 dp from the bottom on pushed screens.
- Speedometer (`ui/Speedometer.kt`): 240° dial to 160 km/h with top-speed mark, smoothed speed ignoring poor fixes, 3-minute graph, moving time and moving-only average, pause, no-signal notice, screen kept on.

## 4.12.1: inline station search, cautious live estimate

- Home From/To rows are typed into directly (`InlineStationField` in `HomeScreen.kt`): top 5 from `StationDb.search`, recent stations when empty, NTES `findStations` fills up to 5 when the offline 2016 list has fewer. `StationDb.search`: substring-in-name matches only for queries of 4+ letters ("mba" no longer finds Coimbatore).
- `LivePosition.MAX_GUESS_MIN` = 20: with an older NTES report the train stays at the last reported place (no "probably at/passed" by timetable), and the live screen says so. Why other apps differ: Where is My Train places trains from passengers' phones (cell towers, offline) and its own servers; Livechart only has NTES reports, which can be 10-20+ min late.

## 4.12.2: keyboard, next train, live position in station lists

- Home: planner back above Recent trains; `InlineStationField` uses `BringIntoViewRequester` (re-run when the keyboard height or the list changes); the tab bar hides while the keyboard is open (`WindowInsets.isImeVisible` in `Tabs`).
- Find trains: for today or all dates with Departure sort, the list scrolls to one train before the first that leaves at or after now − 10 min, with a "Showing trains from now · N have left · Earlier" strip.
- Seats search: `StationPickerDialog` has `focusIdx`, `liveIdx`, `liveText`; `liveIndex(schedule)` (SearchScreen.kt) finds the running instance's anchor station. Boarding list opens there; destination list opens after the later of boarding and the train's position.

## Release history

| Version | versionCode | SHA-256 | Size (bytes) | Commit |
|---|---|---|---|---|
| 4.0 | 14 | `12d7ca09…` | 29,831,948 | |
| 4.1.0 | 15 | `acb56ce8…` | 29,864,720 | `1ac28ec` |
| 4.2.0 | 16 | `fb54d5c6…` | 29,881,104 | `d4a3665` |
| 4.3.0 | 17 | `a2c2bcaf…` | 29,930,252 | `37baffd` |
| 4.4.0 | 18 | `6a96876b…` | 29,946,636 | `4a57aa6` |
| 4.5.0 | 19 | `21c22e35…` | 29,979,536 | `0557a34` |
| 4.6.0 | 20 | `90cd4107…` | 30,028,688 | `019199b` |
| 4.7.0 | 21 | `a9f30791…` | 30,094,320 | `ad07941` |
| 4.7.1 | 22 | `da6e8673…` | 30,110,704 | `783197b` |
| 4.8.0 | 23 | `fbcb15ec…` | 30,127,088 | `fd41b05` |
| 4.8.1 | 24 | `4e73e636…` | 30,127,088 | `d494a22` |
| 4.9.0 | 25 | `d77aa3a6…` | 30,159,856 | `cdccd22` |
| 4.9.1 | 26 | `e49cf7af…` | 30,159,852 | `012417a` |
| 4.9.2 | 27 | `2771e3c0…` | 30,159,856 | `579382d` |
| 4.10.0 | 28 | `b509773eebb147613894646bf24917f3faf62f8786b07ec200f9267f6b6f5894` | 30,176,240 | `48b01c4` |
| 4.11.0 | 29 | `0bd3801fe4adc1a6b8f44e7e7f526c0b81990d2cbf3da40164f2d81341c1d118` | 30,213,616 | `943ca85` |
| 4.12.0 | 30 | `20712956ef3ac08e7417a110c282ed45be32c79978ceedaa7960f8d076d14242` | 30,230,052 | `dbfd6ad` |
| 4.12.1 | 31 | `16ba6c1777afa283d7c0a3609300ab49c94da066e5b7033c9a18823993196172` | 30,230,052 | `96c4e2e` |
| **4.12.2** | 32 | `0721f62b89389d05fe3154aa8b76816456eaaa1525343f9dad33fd8d09c862de` | 30246440 | see `git log` |
