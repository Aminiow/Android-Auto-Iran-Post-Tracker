# Manual37 Iran Post Tracker v9 — test report

Date: 2026-12-26. Environment: Linux x86-64 sandbox, OpenJDK 21.0.13, Android SDK Platform 36 +
Build-Tools 36.0.0, AGP 8.13.2, Gradle 8.13. **No physical Android device and no emulator were
available in this environment**, so on-device behaviour is not claimed anywhere below.

Commands actually run (all from the project root):

```bash
./gradlew cleanTestDebugUnitTest testDebugUnitTest assembleDebug     # BUILD SUCCESSFUL
./gradlew assembleDebug                                              # BUILD SUCCESSFUL
```

Artifacts: `app/build/outputs/apk/debug/app-debug.apk` (6,750,418 bytes) — also shipped as `apk/Manual37-v9-app-debug.apk`,
`aapt2 dump badging` → `versionCode='9' versionName='9.0.0' minSdkVersion:'21' targetSdkVersion:'35'`,
`application-label:'Iran Post Tracker'`, `application-label-fa:'رهگیری پست ایران'`.

## 1. Compilation — tested
- `assembleDebug` builds the shipped source. 47 unit tests compile and pass (0 failures).
- Remaining build output: only the three expected `source/target value 8 is obsolete` warnings.
- Baseline check: the v8 source supplied in the ZIP was built first in the same environment
  (`BUILD SUCCESSFUL in 2m 47s`, 6,226,035-byte APK) to prove the toolchain, not the project, worked.

## 2. Automated tests that passed (47)

`ValidTest` (6) — Persian/Arabic digit normalisation, 13/14/24-digit tracking rule, mobile must be
11 digits starting with `09` (rejects `081…`, `989…`, 10 and 12 digits), partial-input behaviour,
display format vs. mask, passcode ≥ 4 characters.

`StatusMapperTest` (10) — every phrase of the brief §3 tables, ZWNJ + whitespace tolerance, rule
order for ambiguous text, `Unknown` fallback, the 4-step stage projection, "Package Registered is the
only stage needing a mobile", delivered detection incl. the legacy `✓ ` marker, newest-reached step,
`desc | when | where` splitting.

`ReceiptTest` (8) — table rows, `label: value` lines, chips, cost rows + total, route/sender/receiver
bucketing, failure fragment yields no structure but keeps its text, null/empty/garbage input never
throws, encode↔decode round-trip for SQLite storage, copy-text fallback.

`TrackerParsingTest` (6) — digits read from the SVG CAPTCHA (with `display=none` traps and
repeated-digit rejection), magic-byte image detection (PNG/JPEG/SVG/GIF/WebP vs. an HTML error page),
antiforgery token extraction, and the search-form field replay that excludes `ParcelCode`,
`Captcha`, and disabled inputs (including the `<select>` option resolution).

`SmokeTest` (1) — a fresh install boots into the passcode gate with the Light theme and
`MODE_NIGHT_NO`.

`UiFlowTest` (16) — driven by real view clicks under Robolectric (API 34, 411×823 dp xxhdpi,
network never used):
1. `firstRunAsksForAPasscodeThenShowsHome` — creating a passcode unlocks home, hash stored, no parcels.
2. `wrongPasscodeKeepsTheGateShut` — inline error string, stays locked.
3. `addParcelRejectsBadTrackingAndMobile` — both fields show their specific errors, nothing is written.
4. `addParcelAcceptsPersianDigitsAndStoresMobile` — `۵۹۴…` → ASCII code, `۰۹۱۲…` → mobile,
   "show number" off is honoured, label kept.
5. `cardsShowStageStatusAndMobileRules` — 5 seeded parcels, adapter and list both report 5 attached
   rows (wrap-content fix), hero count is `5`, no clipped text in any card, delivered card hides
   "Track now", shows the Delivered pill and the New badge.
6. `filtersNarrowTheList` — Delivered chip → 1 card, All → 5, search `لپ` → 1, `zzz` → 0 plus the
   empty state.
7. `detailsSheetShowsStepsTimelineAndReceiptEntry` — sheet opens with 4 aligned stage tiles, timeline
   rows built, gold receipt button, inline `See more details` link on the acceptance event with an RTL
   base direction, tapping another stage re-paints the list.
8. `mobileGateRejectsShortNumberAndAcceptsValidOne` — `0912` shows the format error; storing
   `09301234567` persists mobile + display preference.
9. `receiptSheetRendersStoredReceiptAndFailureState` — receipt sheet renders route/people/fields/costs
   (>3 view groups) and the failure state shows the exact unavailable message + retry.
10. `themeIsLightByDefaultAndDarkPersists` — default `light`; choosing Dark in the dialog writes the
    pref, sets `MODE_NIGHT_YES`, survives a restart, and does **not** ask for the passcode again.
11. `languageSwitchStaysUnlockedAndFlipsRtl` — switching to Persian writes `fa`, restarts into an RTL
    home screen with the Persian brand string, without re-authentication.
12. `autoLockClosesTheSheetAndRestoresItAfterUnlock` — with "after inactivity" the open sheet is
    closed, the lock page is shown, unlocking restores that exact sheet, and "immediately when the app
    leaves" locks on stop.
13. `statusToastsRenderInAllFourKinds` — toast rows are created in the host (not `android.widget.Toast`).
14. `notificationSheetShowsHistoryAndLogSheetToo` — notification sheet shows the status card + switch;
    the log sheet hides it.
15. `lockSettingsLongPressSavesAndTapLocks` — long-press opens settings, saving writes
    `lockEnabled/lockMode/lockMs` (7 m 30 s verified), tapping the bell-lock icon locks at once.
16. `passcodeChangeDialogValidates` — wrong current code, too-short new code, mismatch are each
    reported inline; after a successful change only the new passcode unlocks.

## 3. Screenshots produced by the tests (also in `design-previews/`)
`01-lock-create`, `02-home-empty`, `03-lock-error`, `04-add-invalid`, `05-home-cards-light-en`,
`05b-home-cards-full`, `06-sheet-details`, `07-gate-invalid`, `08-sheet-receipt`,
`09-sheet-receipt-failed`, `10-dialog-appearance`, `11-home-dark`, `12-home-fa-dark-rtl`,
`13-lock-again`, `13b-sheet-restored`, `14-toasts`, `15-sheet-notifications`, `16-lock-saved`,
`17-home-after-passcode`.

They are rendered by Robolectric's native graphics mode from the real layouts and the shipped fonts
— a faithful geometry/typography check, but **not** a GPU/compositor trace, so shader,
`backdrop`-style and OEM-font differences can still vary on hardware.

## 4. NOT tested here (needs a phone or the live site)
- **Installing and launching the APK on a device.** The APK is built, not installed.
- **Actual notification delivery**, Android 13+ `POST_NOTIFICATIONS` prompt behaviour, and the
  hourly `JobService` firing in the background on real OEM battery policies.
- **Live network flows**: tracking a parcel, CAPTCHA submission,
  `POST /Site/VerifyParcelMobile`, `GET /Site/ParcelDetail`. The HTTP code paths compile and their
  parsing is unit-tested against fixtures, but no request was sent to tracking.post.ir during this
  work — the brief ships no success sample for the receipt, so its field layout in `ReceiptView`
  should be re-checked against a real receipt the first time one is captured.
- **Wireless/ADB installation, on-device RTL font shaping at 120 Hz, gesture/predictive back,
  low-API (< 24) gradient/`layer-list` rendering, and foldable/tablet layouts** beyond the 2-column
  grid asserted in tests.
- Performance with a long parcel list (DiffUtil path is exercised with 5 items only).

## 5. Regression notes from this pass
Five real defects were found by these tests and fixed (see `CHANGELOG.md`): the clipped
list (`WrapGridLayoutManager`), overlapping headline tracking (`letterSpacing`), leading-icon
collision in text fields, lost overlay key on auto-lock (dialogs cleared it while locking), and the
missing `layout_height` attributes that crashed inflation of `view_overview` (`InflateException`,
which is why the theme test existed at all).
