# Livechart: handoff notes

Read this before changing anything. It covers the standing rules, how to build and release, how the code is laid out, what was decided and why, and what was built last.

Latest release: **4.6.0** (versionCode 20), 16 Dec 2026. It built the six features that were approved after 4.5.0 (see "Built in 4.6" below). The backlog is empty.

## Rules that always apply

1. **The user only has a phone.** No terminal, no file access, no Android Studio. Every reply that ships an APK starts with the direct download link, then the SHA-256 and the size in bytes:
   `https://github.com/manishyadavji14-hash/Tata/raw/livechart/dist/livechart.apk`
   Never point them at CI artifacts, the Actions tab or file paths.
2. **Branch `livechart` only.** The app lives on branch `livechart` of `manishyadavji14-hash/Tata`. `main` and the other branches hold unrelated apps (a music player on `main`, `abhyas-cbt`). Commit and push straight to `livechart`. Don't open pull requests into `main` and don't merge.
3. **Keep the signing key.** Release builds are signed with `signing/livechart.jks` (store password, key password and alias are all `livechart`). With any other key Android refuses the update, and the user would have to uninstall and lose their saved data.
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
./gradlew assembleRelease --no-daemon -q
```

Gradle 8.14 (wrapper), Android Gradle Plugin 8.7.3, Kotlin 2.0.21. The first build downloads Gradle and every dependency, so give it a long timeout (10+ minutes).

Fast compile check while working: `./gradlew compileReleaseKotlin --no-daemon -q 2>&1 | grep -E "^e:"`

## Release checklist

1. Bump `versionCode` and `versionName` in `app/build.gradle.kts`.
2. `./gradlew assembleRelease --no-daemon -q`
3. `cp app/build/outputs/apk/release/app-release.apk dist/livechart.apk`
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
| Charts | `filesDir/charts/<train>_<date>_<board>.json` (`ChartCache`) | 2 days back, at most 60 files |
| Schedules | `filesDir/schedules/<train>.json` | 3 days (stale copy used on failure) |
| Train list | `filesDir/train_list.txt` | 20 hours |
| Train notices | prefs `train_alerts` (`TrainAlerts`) | 3 hours |
| Journeys, trips, routes, alarms, favourites, searches, settings | prefs `livechart_store` (`LocalStore`) | until removed; only the last 12 journeys |
| Chart snapshots (what changed between refreshes) | `filesDir/chart_history` (`HistoryStore`) | |
| Comfort choice | prefs `comfort` (`ComfortPrefs.load`, `update`) | until changed |
| Live status, station boards, train instances, full routes (NTES) | `filesDir/ntes/<md5 of query>.json` (`NtesClient.callKept`) | 3 days, at most 150 files |
| Seat watches | prefs `livechart_store`, key `watches` | until removed; at most 20 |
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

## Release history

| Version | versionCode | SHA-256 | Size (bytes) | Commit |
|---|---|---|---|---|
| 4.0 | 14 | `12d7ca09…` | 29,831,948 | |
| 4.1.0 | 15 | `acb56ce8…` | 29,864,720 | `1ac28ec` |
| 4.2.0 | 16 | `fb54d5c6…` | 29,881,104 | `d4a3665` |
| 4.3.0 | 17 | `a2c2bcaf…` | 29,930,252 | `37baffd` |
| 4.4.0 | 18 | `6a96876b…` | 29,946,636 | `4a57aa6` |
| 4.5.0 | 19 | `21c22e35…` | 29,979,536 | `0557a34` |
| **4.6.0** | 20 | `90cd41073f6cd406871d299109f5b9326bba187f9df8f71f9d4af132b7d8e007` | 30,028,688 | see `git log` |
