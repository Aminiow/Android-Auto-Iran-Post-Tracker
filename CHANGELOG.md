# Changelog

## v18.0.0 — 2026-12-26

### Fixes
- **Terminal status is now sticky.** A delivered / expired / invalid parcel can no longer be downgraded
  to a transient "Connection failed · will retry" (or "CAPTCHA required") by a later network error. Such
  parcels keep their finished label, so their "Track now" button stays hidden and the hourly job keeps
  skipping them. (Previously an early run could overwrite an expired/invalid label with a connection
  error, which made the button reappear and the parcel get re-processed.)
- **Hourly job re-arms when a finished parcel is re-opened or force-tracked**, so the paused state always
  reflects the true set of trackable parcels.

## v17.0.0 — 2026-12-26

### Improved
- **Self-suspending hourly job.** The background hourly check now stops automatically once every
  parcel is terminal (delivered / expired / invalid) and re-arms the moment a new non-terminal parcel
  is added, running until that one also reaches a terminal stage. The overview shows "Hourly checks
  paused — no active parcels" while suspended.
- **No notifications for finished parcels.** Terminal parcels are skipped by both manual and hourly
  runs (never re-checked, never notified), and the hourly summary notification is suppressed when a
  run had nothing actionable (only skips).

### Internal
- Shared `Tracker.isTerminal(status, events)` now drives the batch skip, the card "Track now"
  visibility and the hourly-job lifecycle; `Store.hasTrackable()` decides scheduling.

## v16.0.0 — 2026-12-26

### New
- **Sorting.** A sort button in the app bar sorts parcels by code, date added, registered date,
  delivered date, or name — each in both directions (A→Z / Z→A, newest/oldest). The choice persists.
- **Save as image.** The receipt sheet can export the whole receipt to a PNG in Downloads, and the
  parcel sheet can export the full tracking timeline (all steps) to a PNG.
- **Unique auto-names.** Unnamed parcels now get `Parcel #<running> · <UTC timestamp> · <code tail>`
  instead of a 5-digit tail that could collide.

### Fixes
- **Silent receipt notifications.** The events channel is now low-importance (no sound / no heads-up);
  the first v16 launch resets the old audible channel.
- **Copy the whole receipt.** Copying now includes sender, receiver, route, all fields, costs, total and chips.
- **Toasts over the open sheet.** Status toasts now render on top of the receipt / details / logs sheet
  instead of behind it on the main screen.
- **Expired / invalid are terminal.** They are skipped by the hourly job and manual track-all (like
  delivered), and their "Track now" button is hidden.
- **Internet recovery is detected.** A validated-connectivity probe plus a periodic re-check clear the
  offline banner when the connection returns (previously it could stay stuck on "internet is off").

### Removed
- **Useless parcel filters.** Active, Stopped and Skipped chips were removed (not real postal levels).

### Data
- Database migrated to **v7** (new `parcels.added` timestamp, included in backups).

## v15.0.0 — 2026-12-26

### Fixes
- **Theme / language change no longer triggers a full track.** `registerDefaultNetworkCallback` fires
  `onAvailable` immediately for the already-connected network; because changing the theme or language
  (and rotating) calls `recreate()`, that initial callback was kicking off `trackAll()` every time. The
  network callback now only auto-tracks after a genuine offline→online transition (a new
  `networkWasLost` flag, seeded from whether we start offline), so a reconnect still syncs but a
  theme/language change does not.

## v14.0.0 — 2026-12-26

### Features
- **Filter chips now show live counts** in a state colour, e.g. `Active 5`, `Delivered 3`. A filter with
  no matches shows just its label (no number). This applies to both the parcel list filters and the log
  level filters (each level chip counts the rows at or above that level).
- **New parcel stage filters**: `Accepted`, `Prepared`, `Dispatched`, `Delivery` (plus the existing
  `Delivered`) bucket parcels by their latest postal step, alongside the coarse Active / Stopped /
  Expired / Skipped / Invalid filters.
- **Background-activity permission flow**: the app can ask to be exempted from battery optimisation and
  jump to the vendor (MIUI/Xiaomi) auto-start / battery-saver screens so hourly tracking is not killed.
  A one-time prompt appears after unlock, and while the exemption is off a persistent card is shown on
  the notification-history page so it can be enabled later (it reappears if the user turns it back on).

### Build
- `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` and `WAKE_LOCK` permissions; new `ic_battery_alert` icon;
  localised (EN + FA) filter and background strings.

## v13.0.0 — 2026-12-26

### Fixes
- **Expired / invalid tracking numbers are now recognised correctly.** Root cause: the postal site
  answers an expired/invalid search with an **HTTP 400 whose body is JSON** (`{"message": "…"}`), but
  `Tracker.submit()` called `Connection.Response.parse()` without `ignoreContentType(true)`, so jsoup
  threw `UnsupportedMimeTypeException` and every such parcel fell through to "Connection failed · will
  retry". `submit()` now ignores the content type, reads the raw body, and feeds the JSON `message`
  (with `\uXXXX` escapes decoded via a new `unescapeJson`) into the rejection classifier. Verified live:
  expired numbers now read "Expired · postal data is no longer available" and bad numbers "Invalid ·
  tracking number was rejected".
- The first page GET also now uses `ignoreHttpErrors/ignoreContentType` and records the HTTP status in
  the "Tracking page loaded" log, so a non-200 first response is classified instead of thrown.
- **Dark-mode contrast**: the shared `Widget.PT.Button.Text` / `.Outlined` / `.Tonal` styles and the
  input `hintTextColor` used raw `navy_600/700` as text/icon, which was near-invisible on dark surfaces
  (e.g. the "Track now" / "Parcel details" buttons on every parcel card). Switched them to the
  inverting `brand_text` token. Timeline step icons and the selected-step stroke use `brand_text` too.
- **Card / timeline now show the LATEST step, not the first event.** The postal page lists events in DOM
  order, which is *not* chronological — the acceptance row ("قبول مرسوله") comes first even though it is
  the oldest, so delivered parcels were mislabelled "Package Registered". `Tracker.save()` now sorts the
  events newest-first by a parsed Jalali date (new `StatusMapper.jalaliKey`), and the card / timeline use
  the newest line. Delivered parcels now read "✓ مرسوله تحویل گیرنده گردیده است" and the pill says
  Delivered. The receipt's acceptance date uses the new `acceptLine()` (oldest) so it stays correct.
- **Receipt sender / receiver cards were invisible in dark mode.** They reused `bg_captcha_frame`, a
  hardcoded white fill (correct for the CAPTCHA image, wrong on a themed sheet), so `pt_text` turned
  near-white on a white card. Added a themed `bg_person_card` (pt_surface_alt + pt_outline) for those
  cards; the CAPTCHA frame keeps its white background.

## v12.0.0 — 2026-12-25

### UX
- Home: the **search bar and filter chips stay pinned** at the top while the parcel list scrolls
  (moved them out of the scroll container into a fixed header).
- Logs sheet: the **level filter chips stay pinned** above the scrolling list.
- A **scroll-to-top** floating button appears once you scroll down (home and logs) and smoothly
  returns to the top when tapped.

### Diagnostics
- Every log row now carries a stable, machine-readable **error code** (see `Codes.java`) plus the
  human reason, so failures can be grepped from a screenshot or an exported backup and fixed later.
  Network/parse failures also record the exception class + message.
- Database migrated to **v6** (`history.code` column); backups export/import the code.

## v11.0.0 — 2026-12-25

### Detection
- Expired / invalid / unavailable tracking numbers are now classified with the **full reference rules**
  (the sibling Flask app): expired = `شش ماه` or code `1002`; invalid = `نامعتبر`, `یافت نشد`,
  `وجود ندارد`, `اشتباه است`, `مرسوله ای با این مشخصات`. Applied to the search response
  (`#resultsHost` / JSON body) after both automatic and manual CAPTCHA submission, so the real
  postal failures are labelled instead of "connection failed" or "skipped".
- A wrong CAPTCHA (`کد امنیتی …`) is now distinguished from an invalid number and asks for a retry.

### Courier / sender
- The delivery courier **photo** is downloaded with the authenticated session, cached on-device, and
  shown as a circular avatar on both the parcel card and the details sheet (name + photo).

### Logs
- The notification / logs sheet now scrolls correctly (removed the nested fixed-height scroller).
- Copy and Clear act on the **current level filter** only.
- Far more is logged (verbose per-parcel checks, captured events, courier photo, rejections).
- "All" level filter retained; the logs page is now also reachable from **More → Logs**.

### More menu
- New app-bar **More** sheet: About, Help, Logs, Backup (export) and Restore (import, replace/merge).

## v10.0.0 — 2026-12-25

### Status levels
- Parcel cards now show the **granular postal status level** (Package Registered, Entering,
  Preparing, Dispatched, In Transit, Arrived at Destination Facility, Out for Delivery, Delivered)
  on the status pill, falling back to the coarse state only when no known event is present.
  "Delivered" is now written for delivered parcels.

### Fixes
- Expired and invalid tracking numbers are classified from the **first postal page** (and from a
  thrown response), so they are labelled `Expired …` / `Invalid …` instead of the generic
  `Connection failed · will retry`.

### Tracking progress + re-entrancy
- `Tracker` now exposes a per-parcel batch **progress model** (left / processing / done / failed /
  skipped / expired / invalid) with a listener; the home screen renders a progress panel with a
  determinate bar, a "N of M done" summary, the parcel being checked, and a per-parcel list.
- Only one batch runs at a time: a second request — manual "track all" or the hourly job — is
  ignored rather than queued, so **track now cannot interrupt an hourly run and vice-versa**.
  Track buttons are disabled while a run is in progress.

## v9.0.0 — 2026-12-26

### Design system
- Introduced token palettes (`values/colors.xml`, `values-night/colors.xml`): navy brand scale
  (950/900/800/700/600/500/100), gold scale, four notice tints, six status pairs, toast tokens.
- One `Theme.PostTracker` (`Theme.Material3.DayNight.NoActionBar`) with Light/Dark chosen by
  `AppCompatDelegate` night mode; the old `Theme.PostTracker.Dark` id and the Java colour table
  (`configurePalette`, `themed()`) are gone.
- Type scale (`TextAppearance.PT.*`), spacing/radius tokens, shape appearances, shape/button/input/
  chip/switch/toggle styles in `values/styles.xml`.
- Bundled Vazirmatn 33.0.3 (Regular / Medium / Bold, OFL 1.1) + `Ui.fonts()` for API 21-25.
- 45 new hand-made stroke vector icons; new adaptive launcher icon (background gradient + gold route
  mark + monochrome layer) and a proper white notification icon.
- Motion resources (`res/anim`, `res/interpolator`) and activity transitions.
- Every screen/dialog/sheet is now an XML layout; the whole UI was relaid out (see README §1).

### Fixes
- `letterSpacing` values in text appearances were in em units and far too large (headline tracking
  overlapped itself); corrected to −0.02 … 0.14.
- Parcel list rendered only the first rows: `RecyclerView` with `wrap_content` inside a
  `NestedScrollView` measures against an empty height. Added `WrapGridLayoutManager`.
- `TextInputLayout` leading icons collided with the field text because the edit-text style overrode
  Material's padding. Removed the override.
- Language and theme are now persisted explicitly on first run (Light / English defaults) and legacy
  `system` / `black` / `white` values are migrated.
- Lock page: passcode errors show an inline error + shake, and reveal toggle works.
- Auto-lock decision is one function (`shouldLockNow()`) used by the ticker and `onResume`; sheets
  and dialogs are closed and their identity remembered (`detail:<id>`, `gate:<id>`, `receipt:<id>`,
  `notifications`, `logs`, `add`, `appearance`, `lockSettings`, `captcha`) and restored after unlock.
- Mixed-script text (Persian postal lines inside an English UI) gets an RTL base direction instead of
  hanging at the left edge.
- Notification channels and titles are localised; a single `Tracker.channels()` helper creates them;
  the CAPTCHA notification uses the new small icon; hourly report ids can no longer collide.
- `Store` v4 migration adds `mobile`, `mobile_visible`, `receipt`, `receipt_time` without touching
  existing rows; column whitelist kept; `history()` no longer fakes an English string when empty.

### Features
- Extra-details lookup (`See more details` / `دریافت رسید پستی`) against
  `POST /Site/VerifyParcelMobile` + `GET /Site/ParcelDetail`, with antiforgery token handling and
  reason-coded failure states; receipt stored locally and re-renderable offline.
- Add parcel now collects the customer mobile (validated: `09` + exactly 11 digits, Persian digits
  normalised) and a "show this number in the app" preference; masked/hidden where the user chose not
  to display it.
- Detail sheet shows the four-stage progress strip with the date of each stage and per-stage events.
- Designed toasts (success / warning / error / info) replace `android.widget.Toast`.
- Activity-result API replaces `startActivityForResult` for device-credential recovery and the
  recovery file picker; runtime notification permission uses the registered launcher.
- Tests: 47 JUnit + Robolectric tests, plus PNG rendering of every screen state.

## v8.0.0 — 2026-12-25
- Theme selector reduced to Light and Dark with Light as default; legacy values migrated.
## v7.0.0 — 2026-12-25
- Build fixes: SDK path, missing `BottomSheetDialog` import, duplicate `line` variable in
  `buildTimeline(String)`.
