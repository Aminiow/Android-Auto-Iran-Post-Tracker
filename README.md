# Manual37 Iran Post Tracker — Android v9

Package: `com.aminio.iranposttracker` · versionCode `9` · versionName `9.0.0`
minSdk `21` · targetSdk `35` · compileSdk `36` · AGP `8.13.2` · Gradle `8.13` · Java source/target `8`

Parcel tracker for tracking.post.ir. Parcels, events, receipts and the passcode all stay on the
device; the only network traffic is the postal site itself.

---

## 1. What changed in v9

**Visual system (rebuilt)**
- Every colour, radius, spacing and type size now comes from resource tokens
  (`res/values/colors.xml` + `res/values-night/colors.xml`, `dimens.xml`, `styles.xml`) instead of
  hard-coded integers inside Java.
- Light and Dark are two configurations of **one** theme (`Theme.PostTracker` + the `-night`
  qualifier, driven by `AppCompatDelegate.setDefaultNightMode`). Light is the default. There is no
  System / White / Black option.
- Vazirmatn (SIL OFL 1.1, bundled in `res/font`) is applied to every screen, including dialogs and
  sheets, through `Ui.fonts()`, so Persian no longer falls back to the platform Naskh face.
- 45 hand-drawn vector icons (`res/drawable/ic_*.xml`), a new adaptive launcher icon with a
  monochrome layer, and a dedicated white notification icon (`ic_stat`).
- All layouts are XML (`res/layout/*`); nothing is assembled with `new TextView(this)` any more.
- Motion: activity cross-fades, sheet slide, card appear animations, button press lift, error shake,
  and a designed toast (icon tile + heading + body + close + draining progress bar) that replaces
  `android.widget.Toast` everywhere.

**Behaviour**
- Language: `values` + `values-fa` string resources, applied through both
  `AppCompatDelegate.setApplicationLocales` and `LocaleSupport.wrap()` in `attachBaseContext`, so
  Persian/RTL works on API 21+ even where the per-app-locale backend is missing. Switching language
  or theme does **not** require the passcode again.
- Parcel list is a `RecyclerView` with `DiffUtil` and `WrapGridLayoutManager` (2 columns from 620 dp),
  `TextInputLayout` search with clear button, filter chips, empty states per case.
- Detail sheet: identity header, four-stage progress strip (قبول → آماده‌سازی → رهسپاری → توزیع),
  per-stage timeline (dates, times, places), courier line, mobile row, receipt entry, track / copy /
  delete actions.
- Status mapping (`STATUS_MAPPING`, `STATUS_RULES`, ZWNJ + whitespace normalisation) and the
  All / Active / Delivered / Stopped / Expired / Skipped / Invalid filters are preserved and live in
  `StatusMapper` + `StatusUi`.
- **New — extra details / postal receipt:** the app asks for the customer mobile when a parcel is
  added (with a "show this number in the app" switch); `09` + exactly 11 digits is validated and
  Persian digits are normalised first. `See more details` on the `قبول مرسوله` event opens the
  mobile gate, then calls `POST /Site/VerifyParcelMobile` (with the page's antiforgery token) and
  `GET /Site/ParcelDetail`. The returned fragment is parsed schema-free by `Receipt` and rendered by
  `ReceiptView`; it is stored in the database so it can be shown again offline. `Tracker` keeps the
  reason codes (network / not found / expired / rejected) so a success-only future change stays local.
- Auto-lock: same passcode hashing (PBKDF2, 150k iterations), same recovery-file flow, same
  inactivity / on-leave / never modes; the ticker and `onResume` now share one decision
  (`shouldLockNow()`). Open sheets and dialogs are closed on lock and restored after unlock.

## 2. Requirements

- JDK 17 or 21 (the release was built with OpenJDK 21.0.13).
- Android SDK Platform 36 and Build-Tools 36.0.0 (`platform-tools` optional, for ADB install).
- No Android Studio needed — the Gradle wrapper is enough.

## 3. Build

Create the machine-specific SDK pointer first (this file is intentionally **not** shipped):

```powershell
# Windows PowerShell
"sdk.dir=$($env:LOCALAPPDATA\Android\Sdk -replace '\\','/')" | Set-Content local.properties -Encoding ASCII
.\gradlew.bat assembleDebug
```

```bash
# Linux / macOS
printf 'sdk.dir=%s\n' "$ANDROID_HOME" > local.properties
./gradlew assembleDebug
```

APK: `app/build/outputs/apk/debug/app-debug.apk`

## 4. Test

```bash
./gradlew testDebugUnitTest assembleDebug
```

- 47 JUnit tests run on the JVM: validation, status mapping, receipt parsing, CAPTCHA/form helpers,
  and 16 Robolectric UI flows that click real views and assert real geometry.
- Screenshots of every state are written to `app/build/ui-screens/` while `UiFlowTest` runs
  (`01-lock-create.png` … `17-home-after-passcode.png`). See `TEST_REPORT.md` for the full list of
  what was and was not covered.

## 5. Install

```powershell
adb devices
adb install -r app\build\outputs\apk\debug\app-debug.apk
adb shell monkey -p com.aminio.iranposttracker 1
```

## 6. Source map

| File | Responsibility |
| --- | --- |
| `MainActivity` | lifecycle, theme + locale, passcode gate, auto-lock, overlay restore, network banner, tracking orchestration |
| `ParcelAdapter` | parcel cards (state rail, stage icon, status pill, actions) |
| `Sheets` | parcel detail sheet + postal receipt sheet |
| `Dialogs` | add parcel, mobile gate, security code, appearance, lock settings, passcode, prompts |
| `LogSheets` | notification history and tracking logs |
| `Timeline` | stage strip + event rows |
| `Receipt`, `ReceiptView` | extra-details model, tolerant parser, renderer |
| `StatusMapper`, `StatusUi` | brief §3 mapping tables, stages, filters, colours, icons |
| `Store` | SQLite v4 (parcels incl. mobile / receipt, history) |
| `Tracker` | scraping, CAPTCHA, verification and receipt endpoints, notifications |
| `Ui`, `LocaleSupport`, `Valid`, `WrapGridLayoutManager` | design helpers, locale, validation, list measure fix |

## 7. Notes

- `local.properties` is generated per machine and must not be committed or shipped.
- The receipt parser is deliberately schema-free: a success page for the extra-details lookup did not
  exist when v9 was written, so unknown fragment shapes degrade into readable label/value rows
  instead of failing, and the raw text is kept for the copy action.
- Vazirmatn is bundled under the SIL Open Font License 1.1
  (https://github.com/rastikerdar/vazirmatn); the three static weights are in `app/src/main/res/font`.
