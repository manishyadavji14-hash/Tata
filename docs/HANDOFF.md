# Livechart: handoff notes

Read this before changing anything. It covers the standing rules, how to build and release, how the code is laid out, what was decided and why, and the six features the user approved next.

Latest release: **4.5.0** (versionCode 19), commit `0557a34`, 7 Dec 2026.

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
| Live status, station boards | not saved | |

## Decisions to keep

- **Saved charts.** Saved per train, boarding date and boarding station. A saved chart is shown at once; then one `composition` request (at most every 3 minutes, `ChartCache.CHECK_GAP_MS`) asks whether a newer chart exists, and the whole chart is read again only if it does. The old chart stays on screen until the new one is loaded. A chart is final when chart 2 is out and IRCTC names no later charting station (`SavedChart.final`); final charts are not checked again. "Rescan" reads everything again anyway. Only the latest chart is saved (an older chart picked by hand is not). Data from two different charts is never mixed (`ChartCache.sameChart`, `fillGaps`, `ChartEngine.merge`).
- **Home "Find vacant seats"** opens the all-trains list without checking every train (`autoCheck = false`). The user picks comfort and the train first: they said people know their train, and checking every train was slow. The Find trains bottom bar, the assistant and universal search still check automatically.
- **Comfort classes** limit which coaches the all-trains check reads, to make it faster. A single-train check reads every class. A saved chart with only some classes shows "Read all classes".
- **Navigation.** Open one train's chart from a list or from live status with `chart.prefill(train, from, to, date, cls, autoSearch = true)` and then `nav.open(Route.Chart)`, so Back returns there. `nav.goTab(Tab.Seats)` clears the back stack; notifications and the PNR result use it.
- **Map.** Data loads 2 s after the fingers lift (it lagged while panning). Markers are coloured by train type with a delay dot.
- **Background scanning inside WorkManager was left out so far**, because `WebBridge` needs a WebView. Feature 1 below takes this on.

## Pitfalls

- `t("...")` is `@Composable`. Inside `onClick` lambdas, coroutines and view models, read `val hi = LocalHindi.current` during composition and call `Lang.t(hi, "...")`. Outside the UI use `store.language == "hi"`.
- `Lang.kt`: the `HI` map is keyed by the English text. Add new pairs at the end of `HI`, just before the closing `)` of its `mapOf`. Search for the key first: in `mapOf` a duplicate key silently replaces the earlier one. `AI_HELP`, `AI_INTRO` and `CHART_INFO` are in both `EN` and `HI` on purpose. For values in text use `"{0}"` and `.withArgs(...)` (`FindTrains.kt`).
- Kotlin: `break` and `continue` don't work inside `forEach` lambdas (use a `for` loop). A function called `setFoo()` next to a property `var foo` fails with a JVM declaration clash.
- `IrctcClient` switches to `WebBridge` for good (for that client object) after the first blocked or failed call. Offline, a request takes a while to fail (4 attempts plus the WebView), so check the network first when there is a saved copy to show.
- Only touch `dist/livechart.apk` when shipping a release.

## Backlog: the six approved features

The user approved these after 4.5.0. None is built yet. How they look is the agent's call (rule 5).

### 1. Read the chart automatically for "Alert me" journeys

What the user gets: when the chart comes out, the notification already says what is free (for example "15 free, 3 lower"), and opening it shows the seats at once.

- Today, step 1 of `BackgroundWorker.doWork` checks journeys with `alert && !alerted`, from 10 h before the train leaves its source station until 36 h after. A successful `irctc.composition(trainNo, date, from)` means the chart is out, and it posts "Chart prepared" with extras `open=chart` plus train, from, to and date.
- To build: when the chart is out, read it with `ChartEngine.read(...)` for the journey's stretch and save it with `ChartCache.put(...)`. `AppViewModel.fetch` already shows a saved chart first, so opening becomes instant. Count with `hitsOf(read, schedule, b, d)` filtered by the comfort choice (`allowsClass`, `allowsBerth`, `wholeOnly`) and put the counts in the notification. The worker may run in a fresh process, so get the choice with `ComfortPrefs.load(ctx)` rather than `ComfortPrefs.current`.
- Limits: a worker is stopped after 10 minutes, so read only the classes that matter (the comfort classes, if set). Android 12+ restricts starting a foreground service from the background, so don't rely on `setForeground`. `WebBridge` needs the main thread; the worker already calls `composition()`, so this path may already run in the background, but it has never been seen working there. If the read fails, keep today's plain "Chart prepared" notification.

### 2. Seat watch

What the user gets: "Tell me when a 3A lower berth is free on my stretch."

- `ComfortPref` already models it: classes, berth positions (`BerthKind`) and whole way only. `ComfortCard` is the editor.
- To build: a watch list in `LocalStore` (train, date, from, to, `ComfortPref`, berths already reported, active). In `BackgroundWorker`, for each active watch, one `composition` call. When it is a newer chart than the saved one (`ChartCache.sameChart`), read it, save it and notify about matching berths that were not reported before. Stop when the train has left the boarding station.
- A chart only changes at chart 1, chart 2 and at later charting stations (`nextRemote`), so a run costs one small request per watch.

### 3. "My next journey" card on Home

What the user gets: one card with live position, platform, delay, chart status and seats for the next trip.

- Sources: `store.journeys()` (`RecentJourney` with `date`, `departure`, `srcDepartureMs`, `alert`), `store.trips()` (`SavedTrip` with PNR, class, `lastStatus`), `RecentLiveViewModel` in `LiveTab.kt` (headline, delay, platform, next station), `ChartWindow` (chart expected, ready or departed), `ChartCache.get(...)` with `hitsOf` for seat counts.
- Place it above `ChartComingCard` in `HomeScreen.kt`. Buttons: Live status, Seats (`Route.Chart`), Coach position.

### 4. PNR follow-up after the chart

What the user gets: after the chart is prepared, the PNR is checked again, and if it is still RAC or waitlisted, one tap shows vacant seats in that train and class.

- Constraint: the PNR site needs the captcha answer (`PnrClient.captcha()`), so a fully automatic check would have to get past the captcha. Don't build a captcha solver. Tell the user this when presenting the feature.
- To build: when the chart is out for a saved trip whose `lastStatus` is RAC or WL, notify "Chart is out, check your PNR". Tapping it opens the PNR screen with the number filled in and the captcha loaded (Trips already does this with `nav.pendingPnr = pnr; nav.goTab(Tab.Pnr)`; add an `open=pnr` case to `MainActivity.handle`). If the PNR is still RAC or WL, offer vacant seats for that train, class, date and stretch. The PNR result's "Find vacant seats" button already fills everything in with `chart.prefill(...)`.

### 5. Coach position guide

What the user gets: "B2 · 7th from the engine · platform 3 at CNB" next to the seat.

- Sources: IRCTC `Coach.positionFromEngine` (can be 0 for some trains; `JourneyScreen.kt` falls back to class order and warns), NTES per-stop `coachPosition`, `coachClasses` and `platform` (`rakeFrom(...)` and `CoachLayoutDialog` in `CoachLayout.kt`, used from `LiveScreens.kt`).
- To build: show the line on berth cards and in seat plans, with a small rake strip (`TrainRake`) that highlights the coach. Use the boarding station's stop for the platform. Keep the existing warning that positions can differ at the station.

### 6. Offline view

What the user gets: saved charts, the last live status and timetables open without internet, each marked with the time it was saved.

- Charts and schedules are already saved (table above), but there is no list to open them from, and live status and station boards are not saved at all.
- To build: save the last live status per train and the last board per station. When there is no network, or a request fails, show the saved copy with a line such as "Offline · saved 10:42 AM" (`clock(ms)` in `ChartCache.kt`). Add a list of saved charts to open without typing anything. Check the network first (see Pitfalls) so offline screens don't wait for retries.

## Release history

| Version | versionCode | SHA-256 | Size (bytes) | Commit |
|---|---|---|---|---|
| 4.0 | 14 | `12d7ca09…` | 29,831,948 | |
| 4.1.0 | 15 | `acb56ce8…` | 29,864,720 | `1ac28ec` |
| 4.2.0 | 16 | `fb54d5c6…` | 29,881,104 | `d4a3665` |
| 4.3.0 | 17 | `a2c2bcaf…` | 29,930,252 | `37baffd` |
| 4.4.0 | 18 | `6a96876b…` | 29,946,636 | `4a57aa6` |
| **4.5.0** | 19 | `21c22e35a486d98d1cd8e74049e98a2d534427c522623d3a82903d126378a7e0` | 29,979,536 | `0557a34` |
