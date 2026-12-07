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
