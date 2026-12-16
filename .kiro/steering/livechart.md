---
inclusion: always
---

# Livechart

Read `docs/HANDOFF.md` before changing anything: build setup, release checklist, code map, decisions and the backlog.

- The user only has a phone. Every reply that ships an APK starts with the direct download link `https://github.com/manishyadavji14-hash/Tata/raw/livechart/dist/livechart.apk`, then the SHA-256 and the size in bytes.
- Work only on branch `livechart` and push straight to it. `main` and the other branches are unrelated apps: no pull requests into `main`, no merges.
- Sign every release with `signing/livechart.jks` (passwords and alias `livechart`) and bump `versionCode` and `versionName`.
- Every new user-facing string needs a Hindi entry in `ui/Lang.kt`.
- IRCTC and NTES block the sandbox, so say clearly what could not be tested.
