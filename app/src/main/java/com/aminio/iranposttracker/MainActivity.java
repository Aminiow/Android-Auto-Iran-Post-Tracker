package com.aminio.iranposttracker;

import android.app.KeyguardManager;
import android.content.ClipData;
import android.content.Intent;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;
import androidx.core.os.LocaleListCompat;
import androidx.recyclerview.widget.RecyclerView;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton;
import com.google.android.material.textfield.TextInputEditText;
import java.util.ArrayList;
import java.util.List;

/**
 * The single screen of the app: a locked page (passcode) or the home page (overview, search,
 * filters, parcel list). Sheets and dialogs are built by {@link Sheets}, {@link Dialogs} and
 * {@link LogSheets}.
 */
public class MainActivity extends AppCompatActivity {

    private static final String PREFS = "tracker_settings";
    private static final long DEFAULT_LOCK_MS = 300_000L;

    private Store store;
    private final Handler main = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;

    // home views
    private View shell, appBar;
    private RecyclerView list;
    private LinearLayout homeColumn;
    private TextView parcelCount, scheduleText, langChip, appTagline;
    private View offlineBanner, busy, emptyState;
    private TextView emptyTitle, emptyBody;
    private View progressPanel;
    private TextView progressSummary, progressNow;
    private com.google.android.material.progressindicator.LinearProgressIndicator progressBar;
    private LinearLayout progressList;
    private View trackAllTop, trackAllHero;
    private androidx.core.widget.NestedScrollView homeScroll;
    private com.google.android.material.floatingactionbutton.FloatingActionButton fabTop;
    private ExtendedFloatingActionButton fab;
    private ChipGroup filterGroup;
    private TextInputEditText searchField;
    private ParcelAdapter adapter;
    private List<Store.Parcel> shown = new ArrayList<>();

    // state
    private String filter = "All";
    private String sortField = "added";
    private boolean sortAsc = false;
    private boolean unlocked;
    private boolean darkTheme;
    private boolean persian;
    private long lastTouch;
    private String pendingOverlay = "";
    private Runnable lockTick, scheduleTick;
    private boolean configChange;
    private Sheets sheets;
    private Dialogs dialogs;
    private LogSheets logSheets;
    private MoreSheets moreSheets;
    private String pendingImportJson = "";

    private ConnectivityManager connectivity;
    private ConnectivityManager.NetworkCallback networkCallback;
    // Only auto-track on a real offline→online transition. registerDefaultNetworkCallback fires
    // onAvailable immediately for the already-connected network, which (via recreate() on a theme/language
    // change or rotation) was triggering a full track every time. This flag gates that.
    private boolean networkWasLost = false;
    private Runnable connectivityPoll;

    private ActivityResultLauncher<Intent> deviceAuth;
    private ActivityResultLauncher<Intent> recoverySave;
    private ActivityResultLauncher<Intent> recoveryOpen;
    private ActivityResultLauncher<String> permissionRequest;
    private ActivityResultLauncher<Intent> backupSave;
    private ActivityResultLauncher<Intent> backupOpen;
    private String pendingBackupText = "";
    private boolean recoveryPromptPending;

    /**
     * Applies the stored app language to this window's configuration before anything is inflated.
     * AppCompat per-app locales do the same on 33+, but doing it here keeps Persian / RTL working on
     * API 21-32 devices too (and in JVM tests), where the locale backend may be unavailable.
     */
    @Override protected void attachBaseContext(Context newBase) {
        String language = newBase.getSharedPreferences(PREFS, MODE_PRIVATE).getString("language", "en");
        super.attachBaseContext(LocaleSupport.wrap(newBase, language));
    }

    // ---------------------------------------------------------------- lifecycle --
    @Override protected void onCreate(Bundle state) {
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        migrateLegacyPreferences();
        String storedTheme = prefs.getString("theme", "");
        if (!"dark".equals(storedTheme) && !"light".equals(storedTheme)) {
            // v6/v7 wrote "system" / "black" / "white"; only two themes exist now, Light is default.
            storedTheme = "black".equals(storedTheme) ? "dark" : "light";
            prefs.edit().putString("theme", storedTheme).commit();
        }
        String storedLanguage = prefs.getString("language", "");
        if (!"fa".equals(storedLanguage) && !"en".equals(storedLanguage)) {
            storedLanguage = "en";
            prefs.edit().putString("language", storedLanguage).commit();
        }
        darkTheme = "dark".equals(storedTheme);
        persian = "fa".equals(storedLanguage);
        AppCompatDelegate.setDefaultNightMode(darkTheme ? AppCompatDelegate.MODE_NIGHT_YES : AppCompatDelegate.MODE_NIGHT_NO);
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(persian ? "fa" : "en"));
        configChange = prefs.getBoolean("skipLockOnce", false);
        if (configChange) prefs.edit().remove("skipLockOnce").apply();

        super.onCreate(state);
        setTheme(R.style.Theme_PostTracker);
        store = new Store(this);
        sheets = new Sheets(this);
        dialogs = new Dialogs(this);
        logSheets = new LogSheets(this);
        moreSheets = new MoreSheets(this);
        Tracker.channels(this);
        dropExpiredCaptchaSessions();
        refreshHourly();
        registerNetwork();
        registerLaunchers();

        if (!prefs.getBoolean("lockEnabled", true)) home();
        else if (prefs.getString("hash", null) == null) lock();
        else if (!configChange && shouldLock(prefs.getLong("lastActive", 0L))) lock();
        else {
            home();
            main.postDelayed(this::restoreOverlay, 200);
        }
    }

    private void registerLaunchers() {
        deviceAuth = registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
            if (result.getResultCode() == RESULT_OK) dialogs.passcode(true);
            else Ui.toast(this, Ui.T_WARN, getString(R.string.lock_device_unverified));
        });
        recoverySave = registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
            if (result.getResultCode() != RESULT_OK || result.getData() == null) {
                recoveryPromptPending = false;
                notificationPromptFirstTime();
                return;
            }
            try (java.io.OutputStream out = getContentResolver().openOutputStream(result.getData().getData())) {
                out.write(pendingBackupText.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                recoveryPromptPending = false;
                Ui.toast(this, Ui.T_OK, getString(R.string.recovery_saved));
            } catch (Exception e) {
                Ui.toast(this, Ui.T_ERR, getString(R.string.recovery_failed, String.valueOf(e.getMessage())));
            }
            notificationPromptFirstTime();
        });
        recoveryOpen = registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
            if (result.getResultCode() != RESULT_OK || result.getData() == null) return;
            try (java.io.InputStream in = getContentResolver().openInputStream(result.getData().getData());
                 java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream()) {
                byte[] chunk = new byte[2048];
                int read;
                while ((read = in.read(chunk)) > 0) buffer.write(chunk, 0, read);
                String token = "";
                for (String line : buffer.toString("UTF-8").split("\\r?\\n")) {
                    if (line.startsWith("RecoveryKey=")) token = line.substring(12).trim();
                }
                if (!token.isEmpty() && recoveryMatches(token)) dialogs.passcode(true);
                else Ui.toast(this, Ui.T_ERR, getString(R.string.recovery_invalid));
            } catch (Exception e) {
                Ui.toast(this, Ui.T_ERR, getString(R.string.recovery_failed, String.valueOf(e.getMessage())));
            }
        });
        permissionRequest = registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
            prefs.edit().putBoolean("notificationsEnabled", granted).apply();
            if (!granted) Ui.toast(this, Ui.T_WARN, getString(R.string.notify_denied), 4200);
        });
        backupSave = registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
            if (result.getResultCode() != RESULT_OK || result.getData() == null) return;
            try (java.io.OutputStream out = getContentResolver().openOutputStream(result.getData().getData())) {
                out.write(pendingBackupText.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                store.log("Backup exported", getString(R.string.backup_done), false, Store.LV_INFO, Codes.BACKUP_EXPORT);
                Ui.toast(this, Ui.T_OK, getString(R.string.backup_done), 2600);
            } catch (Exception e) {
                Ui.toast(this, Ui.T_ERR, getString(R.string.backup_failed, String.valueOf(e.getMessage())), 4200);
            }
        });
        backupOpen = registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
            if (result.getResultCode() != RESULT_OK || result.getData() == null) return;
            try (java.io.InputStream in = getContentResolver().openInputStream(result.getData().getData());
                 java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream()) {
                byte[] chunk = new byte[4096];
                int read;
                while ((read = in.read(chunk)) > 0) buffer.write(chunk, 0, read);
                String json = buffer.toString("UTF-8");
                if (json.trim().isEmpty() || !json.contains("\"parcels\"")) {
                    Ui.toast(this, Ui.T_ERR, getString(R.string.backup_invalid));
                    return;
                }
                pendingImportJson = json;
                offerImportChoice();
            } catch (Exception e) {
                Ui.toast(this, Ui.T_ERR, getString(R.string.backup_failed, String.valueOf(e.getMessage())), 4200);
            }
        });
    }

    /** Older releases stored settings in getPreferences(); keep their values. */
    private void migrateLegacyPreferences() {
        if (prefs.getBoolean("legacyPrefsMigrated", false)) return;
        SharedPreferences old = getPreferences(MODE_PRIVATE);
        SharedPreferences.Editor editor = prefs.edit();
        for (String key : new String[]{"hash", "salt", "lastActive", "lockMode", "lockMs", "lockEnabled"}) {
            if (!old.contains(key) || prefs.contains(key)) continue;
            Object value = old.getAll().get(key);
            if (value instanceof String) editor.putString(key, (String) value);
            else if (value instanceof Long) editor.putLong(key, (Long) value);
            else if (value instanceof Boolean) editor.putBoolean(key, (Boolean) value);
        }
        editor.putBoolean("legacyPrefsMigrated", true).apply();
    }

    private void dropExpiredCaptchaSessions() {
        for (Store.Parcel parcel : store.parcels()) {
            if (parcel.status != null && parcel.status.contains("CAPTCHA required")
                    && !Tracker.PENDING.containsKey(parcel.id)) {
                store.update(parcel.id, "status", "Stopped · CAPTCHA session expired after app restart · Skipped");
                store.log("CAPTCHA expired", parcel.code + " · previous CAPTCHA session was lost",
                        false, Store.LV_WARNING, Codes.MANUAL_SESSION_LOST);
            }
        }
    }

    @Override protected void onResume() {
        super.onResume();
        if (shouldLockNow()) lock();
        if (unlocked) askPendingCaptcha();
        if (unlocked && homeColumn != null) refresh();
        if (unlocked) maybePromptBattery();
        refreshConnectivity();
        startConnectivityPoll();
    }

    @Override protected void onPause() {
        super.onPause();
        stopConnectivityPoll();
    }

    @Override protected void onStop() {
        super.onStop();
        if (unlocked && !prefs.getBoolean("skipLockOnce", false) && prefs.getBoolean("lockEnabled", true)
                && "immediate".equals(prefs.getString("lockMode", "duration"))) lock();
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        Tracker.setProgressListener(null);
        if (connectivity != null && networkCallback != null) {
            try { connectivity.unregisterNetworkCallback(networkCallback); } catch (Exception ignored) {}
        }
        main.removeCallbacksAndMessages(null);
    }

    @Override public boolean dispatchTouchEvent(android.view.MotionEvent event) {
        if (event.getAction() == android.view.MotionEvent.ACTION_DOWN && unlocked) touch();
        return super.dispatchTouchEvent(event);
    }

    @Override public void onBackPressed() {
        if (sheets.isOpen()) { sheets.close(); return; }
        if (logSheets.isOpen()) { logSheets.close(); return; }
        if (moreSheets.isOpen()) { moreSheets.close(); return; }
        if (dialogs.isOpen()) { dialogs.dismiss(); return; }
        super.onBackPressed();
    }

    // ------------------------------------------------------------------- access --
    Store store() { return store; }

    Sheets sheets() { return sheets; }

    boolean isUnlocked() { return unlocked; }
    SharedPreferences prefs() { return prefs; }
    boolean isPersian() { return persian; }
    String themeName() { return darkTheme ? "dark" : "light"; }
    Handler main() { return main; }

    /** Remembered so the auto-lock can close a modal and reopen it after unlocking. */
    void overlay(String key) { pendingOverlay = key; }

    // --------------------------------------------------------------------- home --
    private void home() {
        unlocked = true;
        touch();
        try { dialogs.stopTicking(); } catch (Exception ignored) {}
        setContentView(R.layout.activity_main);
        shell = findViewById(R.id.homeShell);
        appBar = findViewById(R.id.appBar);
        homeColumn = findViewById(R.id.homeColumn);
        list = findViewById(R.id.parcelList);
        parcelCount = findViewById(R.id.parcelCount);
        scheduleText = findViewById(R.id.scheduleText);
        langChip = findViewById(R.id.langChip);
        offlineBanner = findViewById(R.id.offlineBanner);
        busy = findViewById(R.id.busy);
        emptyState = findViewById(R.id.emptyState);
        emptyTitle = findViewById(R.id.emptyTitle);
        emptyBody = findViewById(R.id.emptyBody);
        progressPanel = findViewById(R.id.progressPanel);
        progressSummary = findViewById(R.id.progressSummary);
        progressNow = findViewById(R.id.progressNow);
        progressBar = findViewById(R.id.progressBar);
        progressList = findViewById(R.id.progressList);
        trackAllTop = findViewById(R.id.btnTrackAllTop);
        trackAllHero = findViewById(R.id.btnTrackAll);
        homeScroll = findViewById(R.id.homeScroll);
        fabTop = findViewById(R.id.fabTop);
        filterGroup = findViewById(R.id.filterGroup);
        fab = findViewById(R.id.fabAdd);
        searchField = findViewById(R.id.searchField);
        Ui.constrainWidth(shell, 760);
        Ui.direction(shell, persian);
        positionToastHost();
        Ui.fonts(findViewById(R.id.root));

        adapter = new ParcelAdapter(new ParcelAdapter.Listener() {
            @Override public void onTrack(Store.Parcel parcel) { trackOne(parcel); }
            @Override public void onDetails(Store.Parcel parcel) { sheets.show(parcel.id); }
            @Override public void onDelete(Store.Parcel parcel) {
                confirmDelete(parcel, () -> {
                    Tracker.PENDING.remove(parcel.id);
                    Tracker.UPDATED.remove(parcel.id);
                    store.delete(parcel.id);
                    refresh();
                    refreshHourly();
                });
            }
            @Override public void onOpened(Store.Parcel parcel) { sheets.show(parcel.id); refresh(); refreshHourly(); }
        });
        list.setAdapter(adapter);
        list.setLayoutManager(grid());
        list.setItemAnimator(new androidx.recyclerview.widget.DefaultItemAnimator() {{
            setAddDuration(220);
            setRemoveDuration(180);
            setMoveDuration(220);
            setChangeDuration(220);
        }});

        findViewById(R.id.btnNotif).setOnClickListener(v -> logSheets.show(false));
        findViewById(R.id.btnMore).setOnClickListener(v -> moreSheets.menu());
        findViewById(R.id.btnLock).setOnClickListener(v -> lock());
        findViewById(R.id.btnLock).setOnLongClickListener(v -> { dialogs.lockSettings(); return true; });
        findViewById(R.id.btnAppearance).setOnClickListener(v -> dialogs.appearance());
        findViewById(R.id.btnAppearance).setOnLongClickListener(v -> { dialogs.appearance(); return true; });
        findViewById(R.id.btnTrackAllTop).setOnClickListener(v -> trackAll(false));
        findViewById(R.id.btnTrackAll).setOnClickListener(v -> trackAll(false));
        sortField = prefs.getString("sortField", "added");
        sortAsc = prefs.getBoolean("sortAsc", false);
        findViewById(R.id.btnSort).setOnClickListener(v -> showSortDialog());
        findViewById(R.id.btnAddHero).setOnClickListener(v -> dialogs.addParcel(null));
        findViewById(R.id.btnOpenLogs).setOnClickListener(v -> logSheets.show(true));
        fab.setOnClickListener(v -> dialogs.addParcel(null));
        if (fabTop != null) fabTop.setOnClickListener(v -> { if (homeScroll != null) homeScroll.smoothScrollTo(0, 0); });
        if (homeScroll != null) homeScroll.setOnScrollChangeListener(
                (androidx.core.widget.NestedScrollView v, int x, int y, int ox, int oy) -> {
                    if (fabTop == null) return;
                    boolean show = y > Ui.dp(MainActivity.this, 320);
                    if (show != (fabTop.getVisibility() == View.VISIBLE)) {
                        fabTop.setVisibility(show ? View.VISIBLE : View.GONE);
                        if (show) fabTop.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(160).start();
                    }
                });
        findViewById(R.id.emptyAction).setOnClickListener(v -> dialogs.addParcel(null));
        langChip.setOnClickListener(v -> dialogs.language());
        langChip.setText(R.string.lang_short);
        appTagline = findViewById(R.id.appTagline);
        appTagline.setText(R.string.brand_tagline);

        buildChips();
        searchField.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { refresh(); }
            @Override public void afterTextChanged(android.text.Editable e) { touch(); }
        });

        setSystemBars();
        refresh();
        updateSchedule();
        startLockTimer();
        if (!recoveryPromptPending) notificationPromptFirstTime();
        askPendingCaptcha();
        Tracker.setProgressListener(this::onTrackerProgress);
        renderProgress();
    }

    /** Called from the tracker's background thread whenever the batch state changes. */
    private void onTrackerProgress() { runOnUiThread(this::renderProgress); }

    /** Paints the batch-progress panel and gates the track buttons while a run is active. */
    private void renderProgress() {
        if (progressPanel == null) return;
        boolean run = Tracker.isRunning();
        if (!run) {
            progressPanel.setVisibility(View.GONE);
            if (busy != null) busy.setVisibility(View.GONE);
            setTrackEnabled(true);
            return;
        }
        setTrackEnabled(false);
        if (busy != null) busy.setVisibility(View.GONE);
        progressPanel.setVisibility(View.VISIBLE);
        java.util.List<Tracker.ProgressItem> items;
        synchronized (Tracker.PROGRESS) { items = new java.util.ArrayList<>(Tracker.PROGRESS); }
        int total = items.size();
        int done = 0;
        String now = "";
        progressList.removeAllViews();
        for (Tracker.ProgressItem it : items) {
            if (!Tracker.PH_LEFT.equals(it.phase) && !Tracker.PH_PROCESSING.equals(it.phase)) done++;
            if (Tracker.PH_PROCESSING.equals(it.phase)) now = it.name;

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(0, Ui.dp(this, 5), 0, Ui.dp(this, 5));
            TextView name = new TextView(this);
            name.setText(it.name);
            name.setMaxLines(1);
            name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            androidx.core.widget.TextViewCompat.setTextAppearance(name, R.style.TextAppearance_PT_Body);
            name.setTextColor(Ui.color(this, R.color.pt_text));
            LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            nameLp.setMarginEnd(Ui.dp(this, 8));
            row.addView(name, nameLp);
            TextView phase = new TextView(this);
            phase.setText(phaseLabel(it.phase));
            androidx.core.widget.TextViewCompat.setTextAppearance(phase, R.style.TextAppearance_PT_Label);
            phase.setTextColor(StatusUi.textColor(this, phaseState(it.phase)));
            row.addView(phase, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            progressList.addView(row);
        }
        if (progressBar != null) {
            progressBar.setMax(Math.max(1, total));
            progressBar.setProgress(done);
        }
        if (progressSummary != null) progressSummary.setText(getString(R.string.progress_summary, done, total));
        if (progressNow != null) {
            progressNow.setText(now.isEmpty() ? "" : getString(R.string.progress_now, now));
            progressNow.setVisibility(now.isEmpty() ? View.GONE : View.VISIBLE);
        }
    }

    private void setTrackEnabled(boolean enabled) {
        if (trackAllTop != null) { trackAllTop.setEnabled(enabled); trackAllTop.setAlpha(enabled ? 1f : 0.5f); }
        if (trackAllHero != null) { trackAllHero.setEnabled(enabled); trackAllHero.setAlpha(enabled ? 1f : 0.5f); }
    }

    private String phaseLabel(String phase) {
        switch (phase) {
            case Tracker.PH_PROCESSING: return getString(R.string.ph_processing);
            case Tracker.PH_DONE: return getString(R.string.ph_done);
            case Tracker.PH_FAILED: return getString(R.string.ph_failed);
            case Tracker.PH_SKIPPED: return getString(R.string.ph_skipped);
            case Tracker.PH_EXPIRED: return getString(R.string.ph_expired);
            case Tracker.PH_INVALID: return getString(R.string.ph_invalid);
            default: return getString(R.string.ph_left);
        }
    }

    private int phaseState(String phase) {
        switch (phase) {
            case Tracker.PH_EXPIRED: return StatusUi.S_EXPIRED;
            case Tracker.PH_INVALID: return StatusUi.S_INVALID;
            case Tracker.PH_FAILED: return StatusUi.S_INVALID;
            case Tracker.PH_SKIPPED: return StatusUi.S_SKIPPED;
            default: return StatusUi.S_ACTIVE;
        }
    }

    /**
     * The designed toasts appear under the brand bar (never on top of it) and inside the same
     * centred column as the content, so they line up with the cards on tablets too.
     */
    private void positionToastHost() {
        final ViewGroup host = findViewById(R.id.toastHost);
        if (host == null) return;
        host.post(() -> {
            int bar = appBar == null ? 0 : appBar.getHeight();
            int top = getResources().getConfiguration().screenWidthDp < 360 ? Ui.dp(this, 4) : Ui.dp(this, 10);
            host.setPadding(0, bar + top, 0, top);
            Ui.constrainWidth(host, 760);
        });
    }

    private void setSystemBars() {
        getWindow().setStatusBarColor(Ui.color(this, R.color.bar_c));
        getWindow().setNavigationBarColor(Ui.color(this, R.color.pt_bg));
        View decor = getWindow().getDecorView();
        int flags = darkTheme ? 0 : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        if (!darkTheme && Build.VERSION.SDK_INT >= 26) flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        decor.setSystemUiVisibility(flags);
        if (appBar != null) {
            androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(appBar, (v, insets) -> {
                androidx.core.graphics.Insets bars = insets
                        .getInsets(androidx.core.view.WindowInsetsCompat.Type.statusBars());
                v.setPadding(v.getPaddingLeft(), bars.top, v.getPaddingRight(), v.getPaddingBottom());
                return insets;
            });
            androidx.core.view.ViewCompat.requestApplyInsets(appBar);
        }
    }

    private RecyclerView.LayoutManager grid() {
        int width = getResources().getConfiguration().screenWidthDp;
        return new WrapGridLayoutManager(this, width >= 620 ? 2 : 1);
    }

    private void buildChips() {
        if (filterGroup == null) return;
        filterGroup.removeAllViews();
        LayoutInflater inflater = LayoutInflater.from(this);
        for (String key : StatusUi.FILTERS) {
            Chip chip = (Chip) inflater.inflate(R.layout.item_filter_chip, filterGroup, false);
            chip.setText(getString(StatusUi.filterLabel(key)));
            chip.setChecked(filter.equals(key));
            chip.setCheckable(true);
            chip.setOnClickListener(v -> {
                filter = key;
                refresh();
            });
            filterGroup.addView(chip);
        }
    }

    /** Repaint each filter chip as "Label  N" with the count in a state colour (hidden when 0). */
    private void updateChipCounts(java.util.List<Store.Parcel> parcels) {
        if (filterGroup == null) return;
        for (int i = 0; i < filterGroup.getChildCount() && i < StatusUi.FILTERS.length; i++) {
            View child = filterGroup.getChildAt(i);
            if (!(child instanceof Chip)) continue;
            Chip chip = (Chip) child;
            String key = StatusUi.FILTERS[i];
            int count = StatusUi.count(key, parcels);
            String label = getString(StatusUi.filterLabel(key));
            if (count > 0) {
                String full = label + "  " + count;
                android.text.SpannableString sp = new android.text.SpannableString(full);
                sp.setSpan(new android.text.style.ForegroundColorSpan(Ui.color(this, StatusUi.countColor(key))),
                        label.length(), full.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                chip.setText(sp);
            } else {
                chip.setText(label);
            }
            chip.setChecked(key.equals(filter));
        }
    }

    // ------------------------------------------------------------------ refresh --
    void refresh() {
        if (!unlocked || list == null) return;
        List<Store.Parcel> parcels = store.parcels();
        if (parcelCount != null) parcelCount.setText(String.valueOf(parcels.size()));
        String query = searchField == null ? "" : searchField.getText().toString().trim().toLowerCase(java.util.Locale.ROOT);
        shown = new ArrayList<>();
        for (Store.Parcel parcel : parcels) {
            if (!StatusUi.matches(filter, parcel)) continue;
            if (!query.isEmpty()) {
                String code = parcel.code == null ? "" : parcel.code.toLowerCase(java.util.Locale.ROOT);
                String label = parcel.label == null ? "" : parcel.label.toLowerCase(java.util.Locale.ROOT);
                if (!code.contains(query) && !label.contains(query)) continue;
            }
            shown.add(parcel);
        }
        applySort(shown);
        adapter.submit(shown);
        updateChipCounts(parcels);
        boolean empty = shown.isEmpty();
        emptyState.setVisibility(empty ? View.VISIBLE : View.GONE);
        list.setVisibility(empty ? View.GONE : View.VISIBLE);
        if (empty) {
            boolean searching = !query.isEmpty();
            emptyTitle.setText(searching ? R.string.empty_search_title : R.string.empty_filter_title);
            emptyBody.setText(searching ? getString(R.string.empty_search_body, query) : getString(R.string.empty_filter_body));
            findViewById(R.id.emptyAction).setVisibility(searching ? View.GONE : View.VISIBLE);
        }
    }

    // ------------------------------------------------------------------- sorting --
    /** Sorts the visible list by the chosen field/direction. Dates come from the Jalali event dates. */
    private void applySort(List<Store.Parcel> list) {
        final boolean asc = sortAsc;
        java.util.Collections.sort(list, (a, b) -> {
            int cmp;
            switch (sortField) {
                case "code": cmp = compareCodes(a.code, b.code); break;
                case "name": cmp = sheets.title(a).compareToIgnoreCase(sheets.title(b)); break;
                case "registered": cmp = Long.compare(registeredKey(a), registeredKey(b)); break;
                case "delivered": cmp = Long.compare(deliveredKey(a), deliveredKey(b)); break;
                case "added":
                default: cmp = Long.compare(a.added, b.added); break;
            }
            if (cmp == 0) cmp = compareCodes(a.code, b.code);
            return asc ? cmp : -cmp;
        });
    }

    private static int compareCodes(String x, String y) {
        String a = x == null ? "" : x, b = y == null ? "" : y;
        try { return Long.compare(Long.parseLong(a.trim()), Long.parseLong(b.trim())); }
        catch (Exception e) { return a.compareToIgnoreCase(b); }
    }

    private static long registeredKey(Store.Parcel p) {
        return StatusMapper.jalaliKey(StatusMapper.splitWhen(
                StatusMapper.parts(StatusMapper.acceptLine(p.events))[1])[0]);
    }

    private static long deliveredKey(Store.Parcel p) {
        return StatusMapper.jalaliKey(StatusMapper.splitWhen(
                StatusMapper.parts(StatusMapper.latestLine(p.events))[1])[0]);
    }

    private void showSortDialog() {
        final String[] fields = {"code", "added", "registered", "delivered", "name"};
        final int[] labels = {R.string.sort_code, R.string.sort_added, R.string.sort_registered,
                R.string.sort_delivered, R.string.sort_name};
        String[] items = new String[fields.length * 2];
        for (int i = 0; i < fields.length; i++) {
            String base = getString(labels[i]);
            boolean dateField = "added".equals(fields[i]) || "registered".equals(fields[i]) || "delivered".equals(fields[i]);
            items[i * 2] = base + " · " + getString(dateField ? R.string.sort_newest : R.string.sort_az);
            items[i * 2 + 1] = base + " · " + getString(dateField ? R.string.sort_oldest : R.string.sort_za);
        }
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle(R.string.sort_title)
                .setItems(items, (d, which) -> {
                    sortField = fields[which / 2];
                    sortAsc = (which % 2 == 1);
                    prefs.edit().putString("sortField", sortField).putBoolean("sortAsc", sortAsc).apply();
                    refresh();
                    Ui.toast(this, Ui.T_INFO, getString(R.string.sort_applied, items[which]), 2200);
                })
                .show();
    }

    // ------------------------------------------------------------------ schedule --
    /**
     * Keeps the hourly job in step with the data: scheduled while any parcel still needs tracking,
     * cancelled once all are terminal (delivered / expired / invalid). A new non-terminal parcel
     * re-arms it; it runs until that parcel also reaches a terminal stage.
     */
    void refreshHourly() {
        if (store.hasTrackable()) HourlyJob.schedule(this, false);
        else HourlyJob.cancel(this);
    }

    void updateSchedule() {
        if (scheduleTick != null) main.removeCallbacks(scheduleTick);
        scheduleTick = new Runnable() {
            @Override public void run() {
                if (!unlocked || scheduleText == null) return;
                if (!store.hasTrackable()) {
                    scheduleText.setText(R.string.schedule_paused);
                    main.postDelayed(this, 5000);
                    return;
                }
                long now = System.currentTimeMillis();
                java.util.Calendar next = java.util.Calendar.getInstance();
                next.setTimeInMillis(now);
                next.set(java.util.Calendar.MINUTE, 0);
                next.set(java.util.Calendar.SECOND, 0);
                next.set(java.util.Calendar.MILLISECOND, 0);
                next.add(java.util.Calendar.HOUR_OF_DAY, 1);
                long last = getSharedPreferences("app", MODE_PRIVATE).getLong("hourlyLast", 0L);
                String ahead = duration((next.getTimeInMillis() - now) / 1000L);
                scheduleText.setText(last > 0
                        ? getString(R.string.overview_next_in, ahead, duration((now - last) / 1000L))
                        : getString(R.string.overview_next_in_only, ahead));
                main.postDelayed(this, 1000);
            }
        };
        main.post(scheduleTick);
    }

    private String duration(long seconds) {
        long value = Math.max(0, seconds);
        long hours = value / 3600, minutes = value % 3600 / 60;
        if (hours > 0) return hours + "h " + minutes + "m";
        if (minutes > 0) return minutes + "m " + value % 60 + "s";
        return value + "s";
    }

    // ----------------------------------------------------------------- app lock --
    void touch() {
        lastTouch = System.currentTimeMillis();
        prefs.edit().putLong("lastActive", lastTouch).apply();
    }

    boolean shouldLock(long last) {
        if (!prefs.getBoolean("lockEnabled", true)) return false;
        String mode = prefs.getString("lockMode", "duration");
        if ("never".equals(mode)) return false;
        if ("immediate".equals(mode)) return last > 0;
        return last > 0 && System.currentTimeMillis() - last >= prefs.getLong("lockMs", DEFAULT_LOCK_MS);
    }

    void lockNow() { lock(); }

    /**
     * Single source of truth for the inactivity decision: used by the one-second ticker, by
     * {@code onResume()} when the app returns from the background, and by the tests.
     */
    boolean shouldLockNow() {
        if (!unlocked || !prefs.getBoolean("lockEnabled", true)) return false;
        String mode = prefs.getString("lockMode", "duration");
        if ("never".equals(mode)) return false;
        if ("immediate".equals(mode)) return true;
        long since = lastTouch > 0 ? System.currentTimeMillis() - lastTouch
                : System.currentTimeMillis() - prefs.getLong("lastActive", 0L);
        return since >= prefs.getLong("lockMs", DEFAULT_LOCK_MS);
    }

    private void startLockTimer() {
        if (lockTick != null) main.removeCallbacks(lockTick);
        if (!prefs.getBoolean("lockEnabled", true)) return;
        lastTouch = System.currentTimeMillis();
        lockTick = () -> {
            if (!unlocked) return;
            if (shouldLockNow()) lock();
            else main.postDelayed(lockTick, 1000);
        };
        main.postDelayed(lockTick, 1000);
    }

    /** Closes every modal, remembers what was open, and shows the passcode scene. */
    private void lock() {
        boolean wasUnlocked = unlocked;
        unlocked = false;
        if (wasUnlocked) {
            if (sheets.isOpen()) sheets.close();
            if (logSheets.isOpen()) logSheets.close();
            if (moreSheets.isOpen()) moreSheets.close();
            if (dialogs.isOpen()) dialogs.dismiss();
        }
        if (lockTick != null) main.removeCallbacks(lockTick);
        showLockPage();
    }

    private void showLockPage() {
        setContentView(R.layout.page_lock);
        Ui.fonts(findViewById(R.id.lockRoot));
        Ui.direction(findViewById(R.id.lockRoot), persian);
        final boolean fresh = prefs.getString("hash", null) == null;
        TextView title = findViewById(R.id.lockTitle);
        TextView subtitle = findViewById(R.id.lockSubtitle);
        final com.google.android.material.textfield.TextInputLayout layout = findViewById(R.id.passLayout);
        final TextInputEditText field = findViewById(R.id.passField);
        com.google.android.material.button.MaterialButton action = findViewById(R.id.btnLockAction);
        title.setText(fresh ? R.string.lock_headline_new : R.string.lock_headline_unlock);
        subtitle.setText(fresh ? R.string.lock_sub_new : R.string.lock_sub_unlock);
        action.setText(fresh ? R.string.lock_action_create : R.string.lock_action_unlock);
        field.setHint(fresh ? R.string.lock_passcode_hint : R.string.lock_passcode_hint);
        findViewById(R.id.btnForgot).setVisibility(fresh ? View.GONE : View.VISIBLE);
        findViewById(R.id.btnForgot).setOnClickListener(v -> forgotPasscode());
        findViewById(R.id.btnLockAppearance).setOnClickListener(v -> dialogs.appearance());
        action.setOnClickListener(v -> submit(fresh, layout, field));
        field.setOnEditorActionListener((tv, id, event) -> {
            submit(fresh, layout, field);
            return true;
        });
        getWindow().setStatusBarColor(Ui.color(this, R.color.bar_c));
        getWindow().setNavigationBarColor(Ui.color(this, R.color.bar_c));
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_VISIBLE);
        if (Build.VERSION.SDK_INT >= 23) {
            findViewById(R.id.lockRoot).setSystemUiVisibility(0);
        }
        field.requestFocus();
    }

    private void submit(boolean fresh, com.google.android.material.textfield.TextInputLayout layout,
                        TextInputEditText field) {
        String value = field.getText().toString();
        if (fresh) {
            if (!Valid.isPasscode(value)) {
                layout.setError(getString(R.string.err_passcode_short));
                Ui.shake(layout);
                return;
            }
            setPasscode(value);
            home();
            createRecoveryBackup();
            return;
        }
        if (!passcodeMatches(value)) {
            layout.setError(getString(R.string.err_passcode_wrong));
            Ui.shake(layout);
            field.setText("");
            return;
        }
        layout.setError(null);
        home();
        main.postDelayed(this::restoreOverlay, 220);
    }

    private void restoreOverlay() {
        String key = pendingOverlay;
        pendingOverlay = "";
        if (key == null || key.isEmpty()) return;
        if (key.startsWith("detail:")) sheets.show(Long.parseLong(key.substring(7)));
        else if ("notifications".equals(key)) logSheets.show(false);
        else if ("logs".equals(key)) logSheets.show(true);
        else if ("menu".equals(key)) moreSheets.menu();
        else if ("about".equals(key)) moreSheets.about();
        else if ("help".equals(key)) moreSheets.help();
        else if ("add".equals(key)) dialogs.addParcel(null);
        else if ("appearance".equals(key) || "language".equals(key)) dialogs.appearance();
        else if ("lockSettings".equals(key)) dialogs.lockSettings();
        else if ("passcode".equals(key) || "resetPasscode".equals(key)) dialogs.passcode(true);
        else if (key.startsWith("gate:")) {
            Store.Parcel parcel = store.byId(Long.parseLong(key.substring(5)));
            if (parcel != null) phoneGate(parcel, null);
        } else if (key.startsWith("receipt:")) loadReceipt(store.byId(Long.parseLong(key.substring(8))), null);
        else if ("captcha".equals(key)) askPendingCaptcha();
    }

    // ------------------------------------------------------------------ passcode --
    boolean passcodeMatches(String value) {
        String saved = prefs.getString("hash", null);
        if (saved == null) return false;
        try {
            return saved.equals(hash(value, android.util.Base64.decode(prefs.getString("salt", ""),
                    android.util.Base64.NO_WRAP)));
        } catch (Exception e) { return false; }
    }

    void setPasscode(String value) {
        byte[] salt = randomBytes(16);
        prefs.edit()
                .putString("salt", android.util.Base64.encodeToString(salt, android.util.Base64.NO_WRAP))
                .putString("hash", hash(value, salt))
                .putBoolean("lockEnabled", true).apply();
    }

    private boolean recoveryMatches(String token) {
        try {
            byte[] salt = android.util.Base64.decode(prefs.getString("recoverySalt", ""), android.util.Base64.NO_WRAP);
            return prefs.getString("recoveryHash", "").equals(hash(token, salt));
        } catch (Exception e) { return false; }
    }

    private String hash(String value, byte[] salt) {
        try {
            return android.util.Base64.encodeToString(
                    javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1")
                            .generateSecret(new javax.crypto.spec.PBEKeySpec(value.toCharArray(), salt, 150000, 256))
                            .getEncoded(), android.util.Base64.NO_WRAP);
        } catch (Exception e) { throw new IllegalStateException(e); }
    }

    private byte[] randomBytes(int size) {
        byte[] out = new byte[size];
        new java.security.SecureRandom().nextBytes(out);
        return out;
    }

    private void createRecoveryBackup() {
        String token = android.util.Base64.encodeToString(randomBytes(32), android.util.Base64.NO_WRAP);
        byte[] salt = randomBytes(16);
        prefs.edit()
                .putString("recoverySalt", android.util.Base64.encodeToString(salt, android.util.Base64.NO_WRAP))
                .putString("recoveryHash", hash(token, salt)).apply();
        pendingBackupText = "IRAN POST TRACKER RECOVERY FILE\nVersion=1\nRecoveryKey=" + token
                + "\n\nKeep this file private. Anyone holding it can reset this app's passcode.\n";
        recoveryPromptPending = true;
        dialogs.recoveryPrompt();
    }

    void saveRecoveryFile() {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_TITLE, "IranPostTracker-Recovery.txt");
        recoverySave.launch(intent);
    }

    void chooseRecoveryFile() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("text/plain");
        recoveryOpen.launch(intent);
    }

    void afterRecoveryPrompt(boolean saved) {
        recoveryPromptPending = false;
        notificationPromptFirstTime();
    }

    void forgotPasscode() {
        KeyguardManager km = (KeyguardManager) getSystemService(KEYGUARD_SERVICE);
        if (km != null && km.isKeyguardSecure()) {
            Intent intent = km.createConfirmDeviceCredentialIntent(getString(R.string.lock_device_verify_title),
                    getString(R.string.lock_device_verify_body));
            if (intent != null) { deviceAuth.launch(intent); return; }
        }
        dialogs.recoveryChoice();
    }

    void confirm(String title, String message, String positive, Runnable onYes) {
        dialogs.confirm(title, message, positive, onYes);
    }

    void confirmDelete(final Store.Parcel parcel, Runnable onYes) {
        dialogs.confirm(getString(R.string.delete_confirm_title),
                getString(R.string.delete_confirm_body, parcel.code),
                getString(R.string.delete), onYes);
    }

    void openPasscode(boolean verified) { dialogs.passcode(verified); }

    private void noop() {}

    // ---------------------------------------------------------------- tracking --
    /** Terminal parcels (delivered / expired / invalid) are never re-tracked. */
    private boolean isTerminal(Store.Parcel parcel) {
        if (parcel == null) return false;
        String s = parcel.status == null ? "" : parcel.status.toLowerCase(java.util.Locale.ROOT);
        return StatusMapper.isDelivered(parcel.status) || StatusMapper.isDelivered(parcel.events)
                || s.contains("expired") || s.contains("invalid")
                || (parcel.status != null && (parcel.status.contains("منقضی") || parcel.status.contains("نامعتبر")));
    }

    void trackAll(final boolean hourly) {
        if (Tracker.isRunning()) { Ui.toast(this, Ui.T_WARN, getString(R.string.track_in_progress), 1800); return; }
        setTrackEnabled(false);
        if (busy != null) busy.setVisibility(View.VISIBLE);
        Ui.toast(this, Ui.T_INFO, getString(R.string.track_running), 1800);
        new Thread(() -> {
            Tracker.Report report = Tracker.checkAll(getApplicationContext(), hourly);
            runOnUiThread(() -> {
                renderProgress();
                refresh();
                updateSchedule();
                refreshHourly();
                askPendingCaptcha();
                if (report.success + report.failed + report.skipped == 0) {
                    Ui.toast(this, Ui.T_WARN, getString(R.string.track_finished_none));
                } else {
                    Ui.toast(this, Ui.T_OK, getString(R.string.track_summary,
                            report.success, report.failed, report.skipped), 4200);
                }
            });
        }, "iran-post-track").start();
    }

    void trackOne(final Store.Parcel parcel) {
        if (parcel == null) return;
        if (Tracker.isRunning()) { Ui.toast(this, Ui.T_WARN, getString(R.string.track_in_progress), 1800); return; }
        if (isTerminal(parcel)) { refreshHourly(); Ui.toast(this, Ui.T_INFO, getString(R.string.track_terminal_skip), 2200); return; }
        if (busy != null) busy.setVisibility(View.VISIBLE);
        new Thread(() -> {
            Tracker.Pending pending = Tracker.check(getApplicationContext(), store, parcel);
            if (pending != null) Tracker.PENDING.put(parcel.id, pending);
            runOnUiThread(() -> {
                if (busy != null) busy.setVisibility(View.GONE);
                refresh();
                refreshHourly();
                if (pending != null) askCaptcha(parcel, pending);
                else if (parcel.checkedSuccessfully) Ui.toast(this, Ui.T_OK, getString(R.string.captcha_updated), 2400);
            });
        }, "iran-post-track-one").start();
    }

    private void askPendingCaptcha() {
        if (!unlocked) return;
        for (Store.Parcel parcel : store.parcels()) {
            Tracker.Pending pending = Tracker.PENDING.get(parcel.id);
            if (pending != null) { askCaptcha(parcel, pending); return; }
        }
    }

    private void askCaptcha(final Store.Parcel parcel, Tracker.Pending pending) {
        if (pending == null || pending.expiresAt <= System.currentTimeMillis()) { captchaExpired(parcel); return; }
        dialogs.captcha(parcel, pending.image, pending.type, pending.expiresAt,
                value -> submitCaptcha(parcel, pending, value));
    }

    void captchaExpired(Store.Parcel parcel) {
        if (parcel == null) return;
        Tracker.expirePending(getApplicationContext(), parcel.id);
        refresh();
        Ui.toast(this, Ui.T_WARN, getString(R.string.captcha_expired_toast));
    }

    private void submitCaptcha(final Store.Parcel parcel, final Tracker.Pending pending, final String value) {
        if (busy != null) busy.setVisibility(View.VISIBLE);
        new Thread(() -> {
            // outcome: 0 saved, 1 expired, 2 invalid, 3 wrong captcha, 4 error
            int outcome;
            try {
                org.jsoup.nodes.Document result = Tracker.submit(pending.session, pending.page, parcel.code, value);
                if (Tracker.save(getApplicationContext(), store, parcel, result, pending.session)) outcome = 0;
                else {
                    int rej = Tracker.classifyRejection(result);
                    if (rej == Tracker.REJ_EXPIRED) {
                        outcome = 1;
                        store.update(parcel.id, "status", Tracker.STATUS_EXPIRED);
                        store.log("Expired tracking number", parcel.code + " · " + Tracker.STATUS_EXPIRED, false, Store.LV_WARNING, Codes.MANUAL_EXPIRED);
                    } else if (rej == Tracker.REJ_INVALID) {
                        outcome = 2;
                        store.update(parcel.id, "status", Tracker.STATUS_INVALID);
                        store.log("Invalid tracking number", parcel.code + " · " + Tracker.STATUS_INVALID, false, Store.LV_WARNING, Codes.MANUAL_INVALID);
                    } else {
                        outcome = 3;
                        store.update(parcel.id, "status", "Stopped · CAPTCHA was rejected · Skipped");
                        store.log("CAPTCHA rejected", parcel.code + " · the security code was not accepted", false, Store.LV_WARNING, Codes.MANUAL_CAPTCHA_REJECT);
                    }
                }
            } catch (Exception e) {
                outcome = 4;
                store.update(parcel.id, "status", "Stopped · CAPTCHA submission failed · Skipped");
                store.log("CAPTCHA submission failed", parcel.code + " · "
                        + e.getClass().getSimpleName() + ": " + e.getMessage(),
                        false, Store.LV_CRITICAL, Codes.MANUAL_SUBMIT_FAIL);
            }
            Tracker.PENDING.remove(parcel.id);
            final int result = outcome;
            runOnUiThread(() -> {
                if (busy != null) busy.setVisibility(View.GONE);
                refresh();
                switch (result) {
                    case 0: Ui.toast(this, Ui.T_OK, getString(R.string.captcha_updated), 2400); break;
                    case 1: Ui.toast(this, Ui.T_WARN, getString(R.string.result_expired), 3200); break;
                    case 2: Ui.toast(this, Ui.T_WARN, getString(R.string.result_invalid), 3200); break;
                    case 3: Ui.toast(this, Ui.T_ERR, getString(R.string.captcha_rejected), 2600); break;
                    default: Ui.toast(this, Ui.T_ERR, getString(R.string.track_one_failed), 2600); break;
                }
            });
        }, "iran-post-captcha").start();
    }

    /**
     * Stores a parcel. @return false when the tracking number is already on the device.
     */
    boolean addParcel(String code, String label, String mobile, boolean mobileVisible) {
        if (!Valid.isTrackingCode(code)) return false;
        String name = (label == null || label.trim().isEmpty()) ? autoName(code) : label.trim();
        if (!store.add(code, name, mobile, mobileVisible)) return false;
        refresh();
        refreshHourly();
        Ui.toast(this, Ui.T_OK, getString(R.string.toast_added), 2600);
        Store.Parcel added = null;
        for (Store.Parcel candidate : store.parcels()) if (code.equals(candidate.code)) { added = candidate; break; }
        if (added != null) trackOne(added);
        return true;
    }

    /**
     * A unique auto-name for an unnamed parcel: a running number + a UTC timestamp + the code tail.
     * The running number guarantees readability, while the timestamp and code keep it collision-free
     * even across imports. The counter is persisted so it survives restarts.
     */
    private String autoName(String code) {
        int seq = prefs.getInt("nameSeq", 0) + 1;
        prefs.edit().putInt("nameSeq", seq).apply();
        java.text.SimpleDateFormat fmt = new java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US);
        fmt.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        String stamp = fmt.format(new java.util.Date());
        return getString(R.string.auto_name, seq, stamp, ParcelAdapter.tail(code, 4));
    }

    // ----------------------------------------------------------- extra details --
    void setMobileAndLoad(final Store.Parcel parcel, final String mobile, final boolean visible,
                          final Dialogs.DetailsCallback callback) {
        if (parcel == null) return;
        store.setMobile(parcel.id, mobile, visible);
        parcel.mobile = Valid.digits(mobile);
        parcel.mobileVisible = visible;
        loadReceipt(parcel, callback);
    }

    /** Opens the receipt sheet with an already resolved result (also used by the tests). */
    void showDetails(Store.Parcel parcel, Tracker.Details details) { sheets.preview(parcel, details); }

    void loadReceipt(final Store.Parcel parcel, final Dialogs.DetailsCallback callback) {
        if (parcel == null) {
            if (callback != null) callback.onResult(null);
            return;
        }
        new Thread(() -> {
            Tracker.Details result = Tracker.details(getApplicationContext(), store, parcel, null);
            runOnUiThread(() -> {
                refresh();
                if (callback != null) callback.onResult(result);
            });
        }, "iran-post-details").start();
    }

    void phoneGate(Store.Parcel parcel, Runnable onSaved) {
        dialogs.phoneGate(parcel, parcel.mobile == null || parcel.mobile.isEmpty(),
                result -> {
                    refresh();
                    if (onSaved != null) onSaved.run();
                });
    }

    // ---------------------------------------------------------------- appearance --
    void applyAppearance(String theme, boolean toPersian) {
        prefs.edit().putString("theme", theme).putString("language", toPersian ? "fa" : "en")
                .putBoolean("skipLockOnce", true).apply();
       Ui.toast(this, Ui.T_OK, getString(R.string.appearance_applied), 2000);
        recreate();
    }

    void saveLock(boolean enabled, String mode, long millis) {
        prefs.edit().putBoolean("lockEnabled", enabled).putString("lockMode", mode).putLong("lockMs", millis).apply();
        if (enabled) startLockTimer();
        else if (lockTick != null) main.removeCallbacks(lockTick);
        Ui.toast(this, Ui.T_OK, getString(R.string.lock_saved), 2400);
    }

    void setNotificationsEnabled(boolean enabled) {
        prefs.edit().putBoolean("notificationsEnabled", enabled).apply();
    }

    /** First run after the passcode exists: asks once, then never nags again. */
    private void notificationPromptFirstTime() {
        if (prefs.getBoolean("notificationPrompted", false)) return;
        prefs.edit().putBoolean("notificationPrompted", true).apply();
        dialogs.notificationPrompt();
    }

    void enableNotifications() {
        prefs.edit().putBoolean("notificationsEnabled", true).apply();
        if (Build.VERSION.SDK_INT >= 33
                && ContextCompat.checkSelfPermission(this, android.Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            permissionRequest.launch(android.Manifest.permission.POST_NOTIFICATIONS);
        } else if (!NotificationManagerCompat.from(this).areNotificationsEnabled()) {
            openNotificationSettings();
        }
    }

    void openNotificationSettings() {
        try {
            Intent intent = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
            startActivity(intent);
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + getPackageName())));
            } catch (Exception ignored) {}
        }
    }

    // ------------------------------------------------------------- background run --
    /** True when the OS is NOT free to kill us in the background (battery optimisation is off). */
    boolean isIgnoringBattery() {
        if (android.os.Build.VERSION.SDK_INT < 23) return true;
        android.os.PowerManager pm = (android.os.PowerManager) getSystemService(POWER_SERVICE);
        try { return pm != null && pm.isIgnoringBatteryOptimizations(getPackageName()); }
        catch (Exception e) { return false; }
    }

    /** Asks the system to exempt us from battery optimisation, then offers the vendor battery screens. */
    void requestBatteryExemption() {
        if (android.os.Build.VERSION.SDK_INT >= 23 && !isIgnoringBattery()) {
            try {
                startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:" + getPackageName())));
                return;
            } catch (Exception ignored) {
                try { startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)); return; }
                catch (Exception ignored2) {}
            }
        }
        openBatterySaverSettings();
    }

    /** Best-effort jump to the MIUI/Xiaomi auto-start + battery-saver screens, with generic fallbacks. */
    void openBatterySaverSettings() {
        Intent[] candidates = new Intent[] {
                new Intent().setComponent(new android.content.ComponentName("com.miui.securitycenter",
                        "com.miui.permcenter.autostart.AutoStartManagementActivity")),
                new Intent().setComponent(new android.content.ComponentName("com.miui.powerkeeper",
                        "com.miui.powerkeeper.ui.HiddenAppsConfigActivity")),
                new Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS),
                new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + getPackageName())),
        };
        for (Intent it : candidates) {
            try {
                it.putExtra("package_name", getPackageName());
                it.putExtra("package", getPackageName());
                it.putExtra("hidden_accessibility_service", getPackageName());
                startActivity(it);
                return;
            } catch (Exception ignored) {}
        }
        Ui.toast(this, Ui.T_ERR, getString(R.string.bg_settings_missing), 2600);
    }

    /** One-time, non-nagging prompt to keep tracking alive in the background. */
    void maybePromptBattery() {
        if (prefs.getBoolean("batteryPrompted", false) || isIgnoringBattery()) return;
        prefs.edit().putBoolean("batteryPrompted", true).apply();
        main.postDelayed(() -> dialogs.confirm(getString(R.string.bg_prompt_title),
                getString(R.string.bg_prompt_body), getString(R.string.bg_enable),
                () -> requestBatteryExemption()), 700);
    }

    // --------------------------------------------------------------------- backup --
    /** Opens the diagnostic logs sheet (also reachable from the overview and the More menu). */
    void openLogs() { logSheets.show(true); }

    /** Writes a timestamped JSON snapshot through the system file picker. */
    void exportBackup() {
        pendingBackupText = store.exportJson();
        if (pendingBackupText.isEmpty()) {
            Ui.toast(this, Ui.T_ERR, getString(R.string.backup_failed, getString(R.string.backup_empty)));
            return;
        }
        String stamp = new java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.ROOT)
                .format(new java.util.Date());
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/json")
                .putExtra(Intent.EXTRA_TITLE, "iranpost-backup-" + stamp + ".json");
        try { backupSave.launch(Intent.createChooser(intent, getString(R.string.backup_export))); }
        catch (Exception e) { Ui.toast(this, Ui.T_ERR, getString(R.string.backup_no_picker)); }
    }

    /** Opens a system file picker to choose a backup to restore. */
    void importBackup() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*");
        try { backupOpen.launch(intent); }
        catch (Exception e) { Ui.toast(this, Ui.T_ERR, getString(R.string.backup_no_picker)); }
    }

    private void offerImportChoice() {
        dialogs.confirm3(getString(R.string.backup_import), getString(R.string.backup_import_question),
                getString(R.string.backup_replace), getString(R.string.backup_merge),
                () -> applyImport(true), () -> applyImport(false));
    }

    private void applyImport(boolean replace) {
        int[] counts = store.importJson(pendingImportJson, replace);
        pendingImportJson = "";
        if (counts.length == 0) {
            Ui.toast(this, Ui.T_ERR, getString(R.string.backup_invalid));
            return;
        }
        Tracker.PENDING.clear();
        Tracker.UPDATED.clear();
        refresh();
        updateSchedule();
        refreshHourly();
        store.log("Backup restored",
                getString(R.string.backup_restored, counts[0], counts[1], counts[2]), false, Store.LV_INFO, Codes.BACKUP_IMPORT);
        Ui.toast(this, Ui.T_OK, getString(R.string.backup_restored, counts[0], counts[1], counts[2]), 4200);
    }

    // ------------------------------------------------------------------- network --
    private void registerNetwork() {
        connectivity = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        if (connectivity == null) return;
        networkCallback = new ConnectivityManager.NetworkCallback() {
            @Override public void onAvailable(Network network) {
                // NET_CAPABILITY_VALIDATED can lag behind onAvailable. Probe until the network is
                // actually usable so the offline banner clears (and a real reconnect is noticed)
                // instead of staying stuck on "internet is off" after connectivity returns.
                scheduleOnlineCheck(0);
            }

            @Override public void onLost(Network network) {
                networkWasLost = true;
                main.postDelayed(() -> runOnUiThread(() -> {
                    if (!hasInternet() && offlineBanner != null) offlineBanner.setVisibility(View.VISIBLE);
                }), 600);
            }
        };
        try {
            if (Build.VERSION.SDK_INT >= 24) connectivity.registerDefaultNetworkCallback(networkCallback);
            else connectivity.registerNetworkCallback(new NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(), networkCallback);
        } catch (Exception ignored) {}
        // If we start offline, the first real connect should auto-track; if already online, the callback
        // that fires at registration must NOT trigger a track (that is what recreate() on theme/language hit).
        networkWasLost = !hasInternet();
    }

    private boolean hasInternet() {
        if (connectivity == null) return false;
        if (Build.VERSION.SDK_INT < 23) {
            android.net.NetworkInfo info = connectivity.getActiveNetworkInfo();
            return info != null && info.isConnected();
        }
        Network network = connectivity.getActiveNetwork();
        if (network == null) return false;
        NetworkCapabilities caps = connectivity.getNetworkCapabilities(network);
        return caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
    }

    /** Probe a few times for a usable (validated) connection; the capability flag can lag onAvailable. */
    private void scheduleOnlineCheck(final int attempt) {
        main.postDelayed(() -> {
            if (hasInternet()) { onNetworkOnline(); return; }
            if (attempt < 10) scheduleOnlineCheck(attempt + 1);
            else runOnUiThread(() -> { if (offlineBanner != null) offlineBanner.setVisibility(View.VISIBLE); });
        }, 1200);
    }

    private void onNetworkOnline() {
        runOnUiThread(() -> {
            if (offlineBanner != null) offlineBanner.setVisibility(View.GONE);
            boolean reconnect = networkWasLost;
            networkWasLost = false;
            // Auto-track only on a genuine drop→reconnect, never on the initial (already-online) callback.
            if (reconnect && unlocked) trackAll(false);
        });
    }

    /** Re-evaluate connectivity and update the banner; used by the poll so a missed callback still heals. */
    private void refreshConnectivity() {
        boolean on = hasInternet();
        runOnUiThread(() -> {
            if (offlineBanner != null) offlineBanner.setVisibility(on ? View.GONE : View.VISIBLE);
            if (on && networkWasLost) { networkWasLost = false; if (unlocked) trackAll(false); }
            else if (!on) networkWasLost = true;
        });
    }

    private void startConnectivityPoll() {
        stopConnectivityPoll();
        connectivityPoll = new Runnable() {
            @Override public void run() {
                refreshConnectivity();
                main.postDelayed(this, 12000);
            }
        };
        main.postDelayed(connectivityPoll, 12000);
    }

    private void stopConnectivityPoll() {
        if (connectivityPoll != null) { main.removeCallbacks(connectivityPoll); connectivityPoll = null; }
    }
}
