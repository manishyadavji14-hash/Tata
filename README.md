# Livechart

Android app that reads the public IRCTC reservation chart after it is prepared, finds vacant berths for your stretch of the journey, and plans seat changes when no single berth is free all the way.

**Download:** [dist/livechart.apk](https://github.com/manishyadavji14-hash/Tata/raw/livechart/dist/livechart.apk)

## Features

- **Train search** with autocomplete from the IRCTC train list, and boarding/destination pickers from the train's route.
- **Full seats:** berths free for your whole stretch, including berths that stay free past your stop.
- **Journey planner:** if no berth covers the whole trip, it chains berths together and shows a step-by-step timeline (take S3/23 till RTM, then move to S5/7 till KOTA). It offers three kinds of plan:
  - **Same coach:** change berth inside one coach.
  - **Same class:** any coach of one class (e.g. Sleeper to Sleeper).
  - **Any class:** mixes classes to cover the most distance.
  Stretches with no vacant berth are shown in red.
- **Coaches:** coaches in order from the engine, each berth drawn as a bar across your stretch.
- **Charts:** pick Chart 1 or Chart 2. Every refresh is saved on the phone, and each snapshot shows which berths became free or got filled since the previous one. Auto-refresh every 5 minutes while the app is open.

## 4.0

- **Complete charts.** Every coach's full chart (IRCTC coachComposition) is read and merged with the class vacancy lists. Berths held under quotas such as TTE only appear in the full chart, and the class lists alone missed them. Seat counts now include total, vacant, partial, booked and unknown, and every free segment shows its quota.
- **Running days.** Train routes are cached on the phone and include the days each train runs. Trains between, all-trains search and the assistant skip trains that don't run on the chosen date.
- **Chart window.** All-trains search only checks trains whose chart is out (Railway Board rule, Dec 2025) and that haven't left your station.
- **New results screen.** Overview, Paths and All Seats tabs, a chart status card (first or second chart), and berth cards showing route coverage and quota.
- **One search box** for a train, route, station or PNR. Home has a journey planner and a shorter services grid.
- **Assistant.** Timetable and live-status cards, dates ("tomorrow", "20 dec", "kal"), follow-up questions, voice input, read-aloud and saved chat history. It works with your own API key or the offline model.

## Added in 2.0

- **Home:** trains between two stations (with swap), live station search, a services grid, "Chart coming up" for recent searches with an **Alert me** button, and search history.
- **Live status:** station timeline with scheduled and expected times, delay, platform, km, a marker on the current station, date picker, coach position, station alarm, share, Google Maps directions. Refreshes every minute.
- **Live station board:** trains arriving in the next 2/4/8 hours, an optional "to" station, All/Local/Non Local filter, and Arrived/Departed/Cancelled badges.
- **PNR status:** you type the answer to IRCTC's captcha. Results can be saved to Trips, shared, or opened in the seat finder with every field filled in.
- **Deboarding chart:** for each station, the berths that become free when passengers get off there.
- **Trips:** saved PNRs and past seat searches.
- **Settings:** English/Hindi, chart and station-alarm notifications, journey reminders, privacy policy, disclaimer, terms.
- **Speedometer:** speed, max, average and distance from GPS.

Live data comes from the NTES app API (`enquiry.indianrail.gov.in/crisns/AppServAnd`). PNR data comes from `indianrail.gov.in/enquiry`. A background worker runs about every 15 minutes for alerts.

## How it works

The app calls the same endpoints as https://www.irctc.co.in/online-charts/:
`trainList`, `trnscheduleenquiry/{train}`, `trainComposition`, `vacantBerth` (per class). If IRCTC's firewall rejects the plain HTTP client, the app retries through a hidden WebView running the official page. IRCTC only answers Indian networks, so turn off any VPN.

Planning uses a dynamic program over vacant segments, sorted by the station where each one ends. Each extra seat change, coach change, class change, and station without a berth adds a cost, and the app picks the cheapest chain.

## Build

```
echo "sdk.dir=/path/to/android-sdk" > local.properties
./gradlew assembleRelease   # JDK 17 or 21
```

The APK is signed with `signing/livechart.jks` (password `livechart`), so new builds install over old ones. Use your own key before publishing to the Play Store.

## Disclaimer

Informational only. Livechart does not book tickets or guarantee seats; the TTE allots berths. Not affiliated with IRCTC or Indian Railways. No login, no personal data collected.
