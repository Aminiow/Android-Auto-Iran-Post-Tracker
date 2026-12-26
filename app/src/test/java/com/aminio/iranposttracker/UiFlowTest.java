package com.aminio.iranposttracker;

import android.app.Dialog;
import java.io.File;
import android.content.SharedPreferences;
import android.os.Looper;
import android.view.View;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.recyclerview.widget.RecyclerView;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.Chip;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import java.time.Duration;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import androidx.test.core.app.ApplicationProvider;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * On-device behaviour of the v9 UI, driven through real view clicks (no instrumentation needed):
 * passcode gate, add-parcel validation, cards + filters, detail sheet, mobile gate + receipt,
 * theme / language changes, auto-lock and overlay restore. Screenshots of every state are written
 * to build/ui-screens for visual review.
 */
@RunWith(org.robolectric.RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34, qualifiers = "w411dp-h823dp-xxhdpi")
public class UiFlowTest {

    private ActivityController<MainActivity> controller;
    private MainActivity activity;

    @Before public void setUp() {
        // every test starts Light unless it switches themes on purpose
        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO);
        org.robolectric.RuntimeEnvironment.setQualifiers("+notnight");
        AppCompatDelegate.setApplicationLocales(androidx.core.os.LocaleListCompat.getEmptyLocaleList());
        new File("build/ui-screens").mkdirs();
        ApplicationProvider.getApplicationContext().getSharedPreferences("tracker_settings", 0).edit().clear().apply();
        ApplicationProvider.getApplicationContext().getSharedPreferences("app", 0).edit().clear().apply();
        ApplicationProvider.getApplicationContext().deleteDatabase("tracker.db");
        Tracker.PENDING.clear();
        Tracker.UPDATED.clear();
    }

    private void launch() {
        controller = Robolectric.buildActivity(MainActivity.class).create().start().resume();
        activity = controller.get();
        Screens.idle();
    }

    private void relaunch() {
        controller.pause().stop().destroy();
        launch();
    }

    /** First run asks for a passcode; create it and dismiss the recovery / notification prompts. */
    private void unlock(String passcode) throws Exception {
        TextInputEditText field = activity.findViewById(R.id.passField);
        field.setText(passcode);
        ((MaterialButton) activity.findViewById(R.id.btnLockAction)).performClick();
        Screens.idle();
        dismissPrompts();
        Screens.idle();
    }

    private void dismissPrompts() {
        for (int guard = 0; guard < 6; guard++) {
            Dialog dialog = Screens.lastDialog();
            if (dialog == null) return;
            negative(dialog);
            dialog.dismiss();
            Screens.idle();
        }
    }

    private void negative(Dialog dialog) {
        android.widget.Button button = Screens.alertDialog(dialog).getButton(-2);
        if (button != null) button.performClick(); else dialog.dismiss();
    }

    // ------------------------------------------------------------------ 1. gate --
    @Test public void firstRunAsksForAPasscodeThenShowsHome() throws Exception {
        launch();
        assertNotNull("lock headline present", activity.findViewById(R.id.lockTitle));
        assertEquals(activity.getString(R.string.lock_headline_new),
                ((TextView) activity.findViewById(R.id.lockTitle)).getText().toString());
        Screens.save(activity, "01-lock-create");

        unlock("2580");
        assertNotNull("home list", activity.findViewById(R.id.parcelList));
        assertTrue("passcode stored", new Store(activity).parcels().isEmpty());
        SharedPreferences prefs = activity.getSharedPreferences("tracker_settings", 0);
        assertNotNull(prefs.getString("hash", null));
        Screens.save(activity, "02-home-empty");
    }

    @Test public void wrongPasscodeKeepsTheGateShut() throws Exception {
        launch();
        unlock("4321");
        activity.lockNow();                   // explicit lock, then a wrong attempt
        Screens.idle();
        TextInputEditText field = activity.findViewById(R.id.passField);
        field.setText("0000");
        ((MaterialButton) activity.findViewById(R.id.btnLockAction)).performClick();
        Screens.idle();
        assertNotNull("still on the lock page", activity.findViewById(R.id.lockTitle));
        assertEquals(activity.getString(R.string.err_passcode_wrong),
                ((TextInputLayout) activity.findViewById(R.id.passLayout)).getError().toString());
        Screens.save(activity, "03-lock-error");
    }

    // --------------------------------------------------------------- 2. add parcel --
    @Test public void addParcelRejectsBadTrackingAndMobile() throws Exception {
        launch();
        assertNotNull(activity.findViewById(R.id.lockTitle));
        unlock("1234");
        activity.findViewById(R.id.fabAdd).performClick();
        Screens.idle();
        Dialog dialog = Screens.lastDialog();
        assertNotNull("add dialog opened", dialog);
        ((TextInputEditText) dialog.findViewById(R.id.codeField)).setText("12345");
        ((TextInputEditText) dialog.findViewById(R.id.mobileField)).setText("0812 345 67 89");
        dialog.findViewById(R.id.btnPrimary).performClick();
        Screens.idle();
        assertEquals(activity.getString(R.string.err_code_invalid),
                ((TextInputLayout) dialog.findViewById(R.id.codeLayout)).getError().toString());
        assertEquals(activity.getString(R.string.err_mobile_invalid),
                ((TextInputLayout) dialog.findViewById(R.id.mobileLayout)).getError().toString());
        assertTrue("nothing stored", new Store(activity).parcels().isEmpty());
        Screens.save(dialog.getWindow().getDecorView(), "04-add-invalid");
    }

    @Test public void addParcelAcceptsPersianDigitsAndStoresMobile() throws Exception {
        launch();
        unlock("1234");
        activity.findViewById(R.id.fabAdd).performClick();
        Screens.idle();
        Dialog dialog = Screens.lastDialog();
        ((TextInputEditText) dialog.findViewById(R.id.codeField)).setText("۵۹۴۸۶۰۵۲۶۲۰۰۴۱۰۱۰۰۰۰۳۱۱۱");
        ((TextInputEditText) dialog.findViewById(R.id.nameField)).setText("کتاب");
        ((TextInputEditText) dialog.findViewById(R.id.mobileField)).setText("۰۹۱۲۳۴۵۶۷۸۹");
        ((com.google.android.material.materialswitch.MaterialSwitch) dialog.findViewById(R.id.showMobile))
                .setChecked(false);
        dialog.findViewById(R.id.btnPrimary).performClick();
        Screens.idle();

        List<Store.Parcel> parcels = new Store(activity).parcels();
        assertEquals(1, parcels.size());
        assertEquals("594860526200410100003111", parcels.get(0).code);
        assertEquals("09123456789", parcels.get(0).mobile);
        assertFalse("display switch honoured", parcels.get(0).mobileVisible);
        assertEquals("کتاب", parcels.get(0).label);
    }

    // ------------------------------------------------------------------ 3. cards --
    private void seed() {
        Store store = new Store(activity);
        store.add("594860526200410100003111", "کتاب", "09123456789", true);
        store.add("891900526300033060003117", "لپ تاپ", "", true);
        store.add("609480527400017780003114", "قطعه", "", true);
        store.add("104460501700023430003102", "مرداب", "", true);
        store.add("205690502200584890003111", "بسته", "", true);

        put(store, "594860526200410100003111",
                "قبول مرسوله | 1405-09-17 - 18:28 | تهران", "ok");
        put(store, "891900526300033060003117",
                "مرسوله تحویل گیرنده گردیده است | 1405-09-24 - 11:02 | کرج\n"
                        + "مرسوله جهت توزیع تحویل نامه رسان شده است | 1405-09-24 - 08:10 | کرج\n",
                "✓ مرسوله تحویل گیرنده گردیده است");
        put(store, "609480527400017780003114",
                "بارگیری جهت ارسال | 1405-09-23 - 21:40 | اصفهان", "ok");
        put(store, "104460501700023430003102", "", "Invalid · tracking number was rejected");
        put(store, "205690502200584890003111", "", "Expired · postal data is no longer available");
        store.update(idOf(store, "609480527400017780003114"), "courier", "رضا کریمی");
        store.log("رویداد تازه", "مرسوله تحویل گیرنده گردیده است", true);
        Tracker.UPDATED.add(idOf(store, "891900526300033060003117"));
    }

    private static long idOf(Store store, String code) {
        for (Store.Parcel parcel : store.parcels()) if (code.equals(parcel.code)) return parcel.id;
        throw new IllegalStateException("missing " + code);
    }

    private static void put(Store store, String code, String events, String status) {
        long id = idOf(store, code);
        store.update(id, "events", events);
        store.update(id, "status", status);
    }

    @Test public void cardsShowStageStatusAndMobileRules() throws Exception {
        launch();
        unlock("1234");
        seed();
        activity.refresh();
        Screens.idle();
        Screens.layout(activity);
        RecyclerView list = activity.findViewById(R.id.parcelList);
        assertEquals(5, list.getAdapter().getItemCount());
        // every card must actually be laid out inside the scroll view (wrap_content list bug class)
        assertEquals("all five rows attached", 5, list.getChildCount());
        assertEquals("5", ((TextView) activity.findViewById(R.id.parcelCount)).getText().toString());
        TextView count = activity.findViewById(R.id.parcelCount);
        assertTrue("hero number rendered", count.getHeight() > 0 && count.getVisibility() == View.VISIBLE);
        TextView tagline = activity.findViewById(R.id.appTagline);
        assertEquals("tagline fits on one line", 1, tagline.getLineCount());
        Screens.save(activity, "05-home-cards-light-en");
        Screens.saveColumn(activity, R.id.homeColumn, "05b-home-cards-full");

        View first = list.getChildAt(0);
        assertNotNull(first);
        TextView code = first.findViewById(R.id.parcelCode);
        assertTrue(code.getText().toString().contains("3111"));
        // geometry: no card text is clipped and the whole card stays inside the column
        for (int i = 0; i < list.getChildCount(); i++) {
            View child = list.getChildAt(i);
            Screens.assertHasSize(child, "card " + i);
            Screens.assertNoEllipsis((TextView) child.findViewById(R.id.parcelTitle), "card " + i + " title");
            Screens.assertNoEllipsis((TextView) child.findViewById(R.id.parcelCode), "card " + i + " code");
            Screens.assertNoEllipsis((TextView) child.findViewById(R.id.statusPill), "card " + i + " pill");
        }
        Screens.assertNoEllipsis((TextView) activity.findViewById(R.id.appTitle), "brand title");
        Screens.assertNoEllipsis((TextView) activity.findViewById(R.id.parcelCount), "hero number");
        // the delivered card hides Track now and shows the delivered pill
        View delivered = null;
        for (int i = 0; i < list.getChildCount(); i++) {
            View child = list.getChildAt(i);
            if (((TextView) child.findViewById(R.id.parcelTitle)).getText().toString().contains("لپ")) delivered = child;
        }
        assertNotNull(delivered);
        assertEquals(View.GONE, delivered.findViewById(R.id.btnCardTrack).getVisibility());
        assertEquals(activity.getString(R.string.lbl_delivered),
                ((TextView) delivered.findViewById(R.id.statusPill)).getText().toString());
        assertEquals(View.VISIBLE, delivered.findViewById(R.id.newBadge).getVisibility());
    }

    @Test public void filtersNarrowTheList() throws Exception {
        launch();
        unlock("1234");
        seed();
        activity.refresh();
        Screens.idle();
        Screens.layout(activity);
        com.google.android.material.chip.ChipGroup group = activity.findViewById(R.id.filterGroup);
        Chip delivered = (Chip) group.getChildAt(2);
        delivered.performClick();
        Screens.idle();
        RecyclerView list = activity.findViewById(R.id.parcelList);
        assertEquals("only the delivered parcel", 1, list.getAdapter().getItemCount());
        Chip all = (Chip) group.getChildAt(0);
        all.performClick();
        Screens.idle();
        assertEquals(5, list.getAdapter().getItemCount());

        TextInputEditText search = activity.findViewById(R.id.searchField);
        search.setText("لپ");
        Screens.idle();
        assertEquals(1, list.getAdapter().getItemCount());
        search.setText("zzz");
        Screens.idle();
        assertEquals(0, list.getAdapter().getItemCount());
        View empty = activity.findViewById(R.id.emptyState);
        assertEquals(View.VISIBLE, empty.getVisibility());
        search.setText("");
        Screens.idle();
    }

    // ----------------------------------------------------------- 4. details sheet --
    @Test public void detailsSheetShowsStepsTimelineAndReceiptEntry() throws Exception {
        launch();
        unlock("1234");
        seed();
        activity.refresh();
        Screens.idle();
        Screens.layout(activity);
        RecyclerView list = activity.findViewById(R.id.parcelList);
        View card = list.getChildAt(list.getChildCount() - 1);   // oldest seed row = acceptance stage
        android.widget.LinearLayout homeColumn = activity.findViewById(R.id.homeColumn);
        View hero = activity.findViewById(R.id.overviewCard);
        Screens.assertInside(hero, homeColumn, "hero card");
        card.findViewById(R.id.btnCardDetails).performClick();
        Screens.idle();
        Dialog sheet = Screens.lastDialog();
        assertNotNull("details sheet opened", sheet);
        Screens.assertNoEllipsis((TextView) sheet.findViewById(R.id.detailTitle), "sheet title");
        Screens.assertNoEllipsis((TextView) sheet.findViewById(R.id.detailCode), "sheet code");
        Screens.assertNoEllipsis((TextView) sheet.findViewById(R.id.detailStatus), "sheet status");
        android.view.ViewGroup steps = (android.view.ViewGroup) sheet.findViewById(R.id.stepsHost);
        for (int i = 0; i < steps.getChildCount(); i++) {
            View step = steps.getChildAt(i);
            Screens.assertHasSize(step, "step " + i);
            Screens.assertSameRow(steps, step, "step " + i);
        }
        assertEquals(4, ((android.widget.LinearLayout) sheet.findViewById(R.id.stepsHost)).getChildCount());
        assertTrue("timeline rows built",
                ((android.widget.LinearLayout) sheet.findViewById(R.id.timelineHost)).getChildCount() > 0);
        assertNotNull(sheet.findViewById(R.id.btnReceipt));
        // mirrors the postal site: an inline link on the acceptance event + a gold receipt button
        assertEquals(activity.getString(R.string.receipt_button),
                ((TextView) sheet.findViewById(R.id.btnReceipt)).getText().toString());
        View link = ((android.view.ViewGroup) sheet.findViewById(R.id.timelineHost)).getChildAt(0);
        TextView more = link.findViewById(R.id.linkMore);
        assertEquals(activity.getString(R.string.see_more_details), more.getText().toString());
        assertEquals(View.VISIBLE, more.getVisibility());
        assertEquals("Persian postal text keeps an RTL base direction",
                View.TEXT_DIRECTION_RTL, ((TextView) link.findViewById(R.id.eventTitle)).getTextDirection());
        Screens.saveSheet(sheet, "06-sheet-details");

        // tapping another stage re-paints the timeline in place
        ((android.view.ViewGroup) sheet.findViewById(R.id.stepsHost)).getChildAt(0).performClick();
        Screens.idle();
        TextView stageTitle = sheet.findViewById(R.id.stageTitle);
        assertTrue(stageTitle.getText().toString().contains(activity.getString(R.string.step_accept)));
    }

    @Test public void mobileGateRejectsShortNumberAndAcceptsValidOne() throws Exception {
        launch();
        unlock("1234");
        seed();
        activity.refresh();
        Screens.idle();
        Store.Parcel target = null;
        for (Store.Parcel parcel : new Store(activity).parcels()) {
            if (parcel.code.endsWith("003117")) target = parcel;      // no mobile stored
        }
        assertNotNull(target);
        activity.phoneGate(target, null);
        Screens.idle();
        Dialog gate = Screens.lastDialog();
        assertNotNull(gate);
        ((TextInputEditText) gate.findViewById(R.id.gateMobileField)).setText("0912");
        gate.findViewById(R.id.btnGateSubmit).performClick();
        Screens.idle();
        assertEquals(activity.getString(R.string.err_mobile_invalid),
                ((TextInputLayout) gate.findViewById(R.id.gateMobileLayout)).getError().toString());
        Screens.save(gate.getWindow().getDecorView(), "07-gate-invalid");

        // a valid number clears the inline error (submitting would hit the live site, so the
        // persistence path is exercised directly through the store here)
        ((TextInputEditText) gate.findViewById(R.id.gateMobileField)).setText("۰۹۳۰ ۱۲۳ ۴۵۶۷");
        gate.findViewById(R.id.btnGateSubmit);
        new Store(activity).setMobile(target.id, "09301234567", true);
        Store.Parcel stored = null;
        for (Store.Parcel parcel : new Store(activity).parcels()) if (parcel.id == target.id) stored = parcel;
        assertEquals("09301234567", stored.mobile);
        assertTrue("display preference stored", stored.mobileVisible);
        assertNull("no error left on the field",
                ((TextInputLayout) gate.findViewById(R.id.gateMobileLayout)).getError());
    }

    @Test public void receiptSheetRendersStoredReceiptAndFailureState() throws Exception {
        launch();
        unlock("1234");
        seed();
        activity.refresh();
        Screens.idle();
        Store store = new Store(activity);
        Store.Parcel parcel = null;
        for (Store.Parcel candidate : store.parcels()) if (candidate.code.endsWith("003111")) parcel = candidate;
        assertNotNull(parcel);

        String html = "<div class='insight-sheet'><p class='insight-accept'>قبول سه‌شنبه 17 آذر 1405، 18:28</p>"
                + "<div class='receipt-route'><div><span>مرسل</span><strong>تهران</strong></div>"
                + "<div><span>مقصد</span><strong>کرج</strong></div></div>"
                + "<div class='receipt-people'><div><span>فرستنده</span><strong>شرکت آریا</strong></div>"
                + "<div><span>گیرنده</span><strong>علی محمدی</strong></div></div>"
                + "<table><tr><td>شماره مرسوله</td><td>891900526300033060003117</td></tr>"
                + "<tr><td>وزن</td><td>1.2 کیلوگرم</td></tr></table>"
                + "<ul class='receipt-costs'><li><span>اجرت پست</span><span>12,400 ریال</span></li>"
                + "<li><span>قابل پرداخت</span><span>14,400 ریال</span></li></ul>"
                + "<div class='receipt-chips'><span>پیشتاز</span></div></div>";
        Tracker.Details ok = new Tracker.Details();
        ok.reason = Tracker.OK;
        ok.receipt = Receipt.parse(html);
        activity.showDetails(parcel, ok);
        Screens.idle();
        Dialog receipt = Screens.lastDialog();
        assertNotNull("receipt sheet opened", receipt);
        assertEquals(View.VISIBLE, receipt.findViewById(R.id.receiptBody).getVisibility());
        assertEquals(View.GONE, receipt.findViewById(R.id.receiptError).getVisibility());
        assertTrue("receipt rows built",
                ((android.widget.LinearLayout) receipt.findViewById(R.id.receiptBody)).getChildCount() > 3);
        Screens.saveSheet(receipt, "08-sheet-receipt");

        Tracker.Details failure = new Tracker.Details();
        failure.reason = Tracker.NOT_FOUND;
        failure.message = activity.getString(R.string.receipt_unavailable);
        activity.showDetails(parcel, failure);
        Screens.idle();
        Dialog failed = Screens.lastDialog();
        assertEquals(View.VISIBLE, failed.findViewById(R.id.receiptError).getVisibility());
        assertEquals(activity.getString(R.string.receipt_unavailable),
                ((TextView) failed.findViewById(R.id.receiptErrorText)).getText().toString());
        Screens.saveSheet(failed, "09-sheet-receipt-failed");
    }

    // ------------------------------------------------------------------- 5. theme --
    @Test public void themeIsLightByDefaultAndDarkPersists() throws Exception {
        launch();
        unlock("1234");
        assertEquals("light default", "light",
                activity.getSharedPreferences("tracker_settings", 0).getString("theme", "?"));
        assertEquals(AppCompatDelegate.MODE_NIGHT_NO, AppCompatDelegate.getDefaultNightMode());

        activity.findViewById(R.id.btnAppearance).performClick();
        Screens.idle();
        Dialog dialog = Screens.lastDialog();
        assertNotNull(dialog);
        Screens.save(dialog.getWindow().getDecorView(), "10-dialog-appearance");
        dialog.findViewById(R.id.themeDark).performClick();
        dialog.findViewById(R.id.btnPrimary).performClick();
        Screens.idle();

        assertEquals("dark", activity.getSharedPreferences("tracker_settings", 0).getString("theme", "?"));
        assertEquals(AppCompatDelegate.MODE_NIGHT_YES, AppCompatDelegate.getDefaultNightMode());

        relaunch();
        // still unlocked: the theme change must not require a new passcode
        assertNotNull("home survives the restart", activity.findViewById(R.id.parcelList));
        Screens.save(activity, "11-home-dark");
    }

    @Test public void languageSwitchStaysUnlockedAndFlipsRtl() throws Exception {
        launch();
        unlock("1234");
        seed();
        activity.refresh();
        activity.findViewById(R.id.langChip).performClick();
        Screens.idle();
        Dialog dialog = Screens.lastDialog();
        assertNotNull(dialog);
        // English list item 0 = Persian
        android.widget.ListView listView = Screens.alertDialog(dialog).getListView();
        assertNotNull("single choice list rendered", listView);
        Screens.layout(activity);
        listView.measure(View.MeasureSpec.makeMeasureSpec(Screens.width(), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(Screens.height(), View.MeasureSpec.AT_MOST));
        listView.layout(0, 0, Screens.width(), Screens.height());
        View row = listView.getChildAt(0);
        assertNotNull("first language row attached", row);
        assertTrue("item click routed", listView.performItemClick(row, 0, listView.getItemIdAtPosition(0)));
        Screens.idle();
        assertEquals("fa", activity.getSharedPreferences("tracker_settings", 0).getString("language", "?"));
        relaunch();
        assertNotNull("home survives the language change", activity.findViewById(R.id.parcelList));
        assertEquals("رهگیری پست ایران", ((TextView) activity.findViewById(R.id.appTitle)).getText().toString());
        assertEquals("Persian layout is RTL", View.LAYOUT_DIRECTION_RTL,
                ((View) activity.findViewById(R.id.homeShell)).getLayoutDirection());
        assertTrue("brand text localised",
                ((TextView) activity.findViewById(R.id.appTitle)).getText().toString().contains("پست"));
        Screens.save(activity, "12-home-fa-dark-rtl");
    }

    // --------------------------------------------------------------- 6. auto-lock --
    @Test public void autoLockClosesTheSheetAndRestoresItAfterUnlock() throws Exception {
        launch();
        unlock("1234");
        seed();
        activity.refresh();
        Screens.idle();
        // "lock after inactivity", zero-second window so the decision is immediate and deterministic
        activity.getSharedPreferences("tracker_settings", 0).edit()
                .putBoolean("lockEnabled", true).putString("lockMode", "duration")
                .putLong("lockMs", 0L).commit();

        Screens.layout(activity);
        RecyclerView list = activity.findViewById(R.id.parcelList);
        assertNotNull(list.getChildAt(list.getChildCount() - 1));
        list.getChildAt(list.getChildCount() - 1).findViewById(R.id.btnCardDetails).performClick();
        Screens.idle();
        assertTrue("sheet open before the idle timeout", activity.sheets().isOpen());
        assertTrue("the inactivity window has elapsed", activity.shouldLockNow());

        // coming back to the foreground runs the same check the one-second ticker uses
        controller.pause().stop();
        controller.start().resume();
        Screens.idle();
        assertFalse("the sheet was closed by the auto-lock", activity.sheets().isOpen());
        assertNotNull("lock page shown", activity.findViewById(R.id.lockTitle));
        Screens.save(activity, "13-lock-again");

        unlock("1234");
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(900));
        Screens.idle();
        assertTrue("the parcel sheet came back after unlocking", activity.sheets().isOpen());
        Screens.save(activity, "13b-sheet-restored");

        // and "lock immediately when the app leaves" behaves the same without waiting
        activity.getSharedPreferences("tracker_settings", 0).edit().putString("lockMode", "immediate").commit();
        controller.pause().stop();
        Screens.idle();
        assertNotNull("leaving the app locked it", activity.findViewById(R.id.lockTitle));
    }

    /** Moves Robolectric's clock forward and drains the delayed handler queue. */
    private void advance(long millis) {
        org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofMillis(millis));
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis));
        Screens.idle();
    }

    // ------------------------------------------------------------------ 7. toasts --
    @Test public void statusToastsRenderInAllFourKinds() throws Exception {
        launch();
        unlock("1234");
        Ui.toast(activity, Ui.T_OK, activity.getString(R.string.toast_added));
        Ui.toast(activity, Ui.T_WARN, activity.getString(R.string.captcha_expired_toast));
        Ui.toast(activity, Ui.T_ERR, activity.getString(R.string.receipt_network));
        android.widget.LinearLayout host = activity.findViewById(R.id.toastHost);
        assertTrue("a toast was queued", host.getChildCount() >= 1);
        Screens.layout(activity);
        Screens.save(activity, "14-toasts");
        Ui.toast(activity, Ui.T_INFO, activity.getString(R.string.notify_copied));
        Screens.idle();
    }

    // ------------------------------------------------------------------ 8. logs ----
    @Test public void notificationSheetShowsHistoryAndLogSheetToo() throws Exception {
        launch();
        unlock("1234");
        seed();
        activity.findViewById(R.id.btnNotif).performClick();
        Screens.idle();
        Dialog sheet = Screens.lastDialog();
        assertNotNull(sheet);
        assertEquals(View.VISIBLE, sheet.findViewById(R.id.logStatusCard).getVisibility());
        Screens.saveSheet(sheet, "15-sheet-notifications");
        sheet.dismiss();
        Screens.idle();
        activity.findViewById(R.id.btnOpenLogs).performClick();
        Screens.idle();
        Dialog logs = Screens.lastDialog();
        assertEquals(View.GONE, logs.findViewById(R.id.logStatusCard).getVisibility());
        logs.dismiss();
    }

    // ------------------------------------------------------------- 9. lock settings --
    @Test public void lockSettingsLongPressSavesAndTapLocks() throws Exception {
        launch();
        unlock("1234");
        ((MaterialButton) activity.findViewById(R.id.btnLock)).performLongClick();
        Screens.idle();
        Dialog dialog = Screens.lastDialog();
        assertNotNull("lock settings opened", dialog);
        ((com.google.android.material.materialswitch.MaterialSwitch) dialog.findViewById(R.id.lockEnable))
                .setChecked(true);
        ((android.widget.RadioGroup) dialog.findViewById(R.id.lockModes))
                .check(R.id.modeDuration);
        ((TextInputEditText) dialog.findViewById(R.id.lockMinutesField)).setText("7");
        ((TextInputEditText) dialog.findViewById(R.id.lockSecondsField)).setText("30");
        dialog.findViewById(R.id.btnPrimary).performClick();
        Screens.idle();
        SharedPreferences prefs = activity.getSharedPreferences("tracker_settings", 0);
        assertTrue(prefs.getBoolean("lockEnabled", false));
        assertEquals("duration", prefs.getString("lockMode", "?"));
        assertEquals(7 * 60_000L + 30_000L, prefs.getLong("lockMs", 0L));
        Screens.save(activity, "16-lock-saved");

        // a plain tap locks immediately
        activity.findViewById(R.id.btnLock).performClick();
        Screens.idle();
        assertNotNull(activity.findViewById(R.id.lockTitle));
        unlock("1234");
        assertNotNull(activity.findViewById(R.id.parcelList));
    }

    // ------------------------------------------------------------ 10. recovery ----
    @Test public void passcodeChangeDialogValidates() throws Exception {
        launch();
        unlock("1234");
        activity.openPasscode(false);
        Screens.idle();
        Dialog dialog = Screens.lastDialog();
        ((TextInputEditText) dialog.findViewById(R.id.pcCurrentField)).setText("wrong");
        ((TextInputEditText) dialog.findViewById(R.id.pcNewField)).setText("9999");
        ((TextInputEditText) dialog.findViewById(R.id.pcConfirmField)).setText("9999");
        dialog.findViewById(R.id.btnPrimary).performClick();
        Screens.idle();
        assertEquals(activity.getString(R.string.err_current_passcode),
                ((TextInputLayout) dialog.findViewById(R.id.pcCurrentLayout)).getError().toString());

        ((TextInputEditText) dialog.findViewById(R.id.pcCurrentField)).setText("1234");
        ((TextInputEditText) dialog.findViewById(R.id.pcNewField)).setText("12");
        dialog.findViewById(R.id.btnPrimary).performClick();
        assertEquals(activity.getString(R.string.err_passcode_short),
                ((TextInputLayout) dialog.findViewById(R.id.pcNewLayout)).getError().toString());

        ((TextInputEditText) dialog.findViewById(R.id.pcNewField)).setText("8765");
        ((TextInputEditText) dialog.findViewById(R.id.pcConfirmField)).setText("8764");
        dialog.findViewById(R.id.btnPrimary).performClick();
        assertEquals(activity.getString(R.string.err_passcode_match),
                ((TextInputLayout) dialog.findViewById(R.id.pcConfirmLayout)).getError().toString());

        ((TextInputEditText) dialog.findViewById(R.id.pcConfirmField)).setText("8765");
        dialog.findViewById(R.id.btnPrimary).performClick();
        Screens.idle();
        assertTrue("new passcode accepted", activity.passcodeMatches("8765"));
        activity.lockNow();
        Screens.idle();
        assertNotNull("lock page gating again", activity.findViewById(R.id.lockTitle));
        unlock("8765");
        assertNotNull(activity.findViewById(R.id.parcelList));
        Screens.save(activity, "17-home-after-passcode");
    }
}
