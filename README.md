# Android Auto Iran Post Tracker

A native Android (Java) parcel tracker for **tracking.post.ir** (Iran Post). It is the companion app
to the [Flask Iran-Manual-Post-Tracker](https://github.com/Aminiow/Iran-Manual-Post-Tracker). All data
stays on the device; the app talks to the postal site directly.

> Unofficial tool. Not affiliated with the National Iranian Post Company. Use responsibly.

## Features

- **Add & track parcels** by tracking number, with automatic + hourly background checks.
- **Manual CAPTCHA** flow (the postal site requires it) plus automatic CAPTCHA reading when possible.
- **Granular postal status** on each card: Registered → Entering → Preparing → Dispatched → In Transit
  → Arrived at Destination → Out for Delivery → **Delivered**; plus **Expired** and **Invalid** detection.
- **Latest-step aware**: events are sorted by Jalali date so a delivered parcel shows the delivery step,
  not the acceptance step.
- **Courier / sender photo** cached on-device and shown as a circular avatar.
- **Postal receipt** capture (sender, receiver, route, fields, costs, total) with **copy** and
  **save-as-image** (PNG to Downloads), and a **full-timeline image** export.
- **Rich logs** with severity levels (Verbose/Debug/Info/Warning/Critical), stable **error codes** for
  later triage, level filters with counts, copy/clear (scoped to the current filter).
- **Backup / restore**: timestamped JSON (parcels, logs, settings, embedded courier photos) with
  **Replace** or **Merge** import.
- **Sorting** (code, date added, registered, delivered, name; A→Z / Z→A) and **filters** with live counts.
- **Light / Dark themes** (contrast-safe) and **Persian / English** UI (RTL supported).
- **App lock** (passcode), notifications, and a self-suspending hourly job (stops when every parcel is
  terminal, re-arms when a new active parcel arrives).

## Install

Download the APK from the [latest release](../../releases) and install it (allow "install unknown apps").
Verify integrity with the SHA-256 / MD5 checksums published in the release notes.

## Build from source

Requires JDK 17 and Android SDK (compileSdk 36, minSdk 21, targetSdk 35).

```bash
git clone https://github.com/Aminiow/Android-Auto-Iran-Post-Tracker.git
cd Android-Auto-Iran-Post-Tracker
./gradlew assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
./gradlew test                 # JUnit + Robolectric
```

Or open the project in Android Studio and run `app`.

## Project layout

```
app/src/main/java/com/aminio/iranposttracker/
  MainActivity.java   UI, filters, sorting, progress, lock, backup, connectivity
  Tracker.java        jsoup scraping, CAPTCHA, status classification, notifications, courier photo
  HourlyJob.java      self-suspending hourly JobService
  Store.java          SQLite (parcels + history), backup JSON import/export
  Receipt.java / ReceiptView.java   postal receipt parsing + rendering
  StatusMapper.java / StatusUi.java postal status mapping, filters, counts, colours
  Sheets.java / LogSheets.java / MoreSheets.java / Dialogs.java   bottom sheets & dialogs
  ParcelAdapter.java / Timeline.java / Ui.java / Codes.java / Valid.java
app/src/main/res/     XML layouts, vector icons, light + night colour tokens, Vazirmatn fonts
```

## Data & privacy

- Everything (parcels, logs, receipts, courier photos, settings) is stored locally in the app's private
  SQLite DB / files. Nothing is uploaded to any server other than the postal site you query.
- The passcode hash is stored locally and is intentionally **not** included in backups.

## Permissions

`INTERNET`, `ACCESS_NETWORK_STATE`, `POST_NOTIFICATIONS`, `RECEIVE_BOOT_COMPLETED`,
`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, `WAKE_LOCK`.

## Versioning

Every functional change bumps the version (versionCode == major*100 semantics aside, it increments by 1
per release). See [CHANGELOG.md](CHANGELOG.md).

## License

GPL-3.0. See [LICENSE](LICENSE). Bundled Vazirmatn font is OFL-1.1.
