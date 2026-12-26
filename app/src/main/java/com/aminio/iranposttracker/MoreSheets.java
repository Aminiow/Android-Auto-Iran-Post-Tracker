package com.aminio.iranposttracker;

import android.content.Context;
import android.content.pm.PackageManager;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.TextView;
import androidx.core.widget.NestedScrollView;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;

/** The "More" menu and its About / Help sheets. Backup and restore are delegated to the host. */
final class MoreSheets {

    private final MainActivity host;
    private final Context c;
    private BottomSheetDialog current;
    private String key = "";

    MoreSheets(MainActivity host) {
        this.host = host;
        this.c = host;
    }

    boolean isOpen() { return current != null && current.isShowing(); }
    String key() { return key; }

    void close() {
        if (current != null && current.isShowing()) current.dismiss();
        current = null;
        key = "";
    }

    void menu() {
        View root = LayoutInflater.from(c).inflate(R.layout.sheet_more, null);
        root.findViewById(R.id.btnAbout).setOnClickListener(v -> { close(); about(); });
        root.findViewById(R.id.btnHelp).setOnClickListener(v -> { close(); help(); });
        root.findViewById(R.id.btnLogs).setOnClickListener(v -> { close(); host.openLogs(); });
        root.findViewById(R.id.btnExport).setOnClickListener(v -> { close(); host.exportBackup(); });
        root.findViewById(R.id.btnImport).setOnClickListener(v -> { close(); host.importBackup(); });
        open(root, "menu");
    }

    void about() {
        View root = info(R.string.about_kicker, R.string.about_title, aboutBody());
        open(root, "about");
    }

    void help() {
        View root = info(R.string.help_kicker, R.string.help_title, c.getString(R.string.help_body));
        open(root, "help");
    }

    private View info(int kickerRes, int titleRes, String body) {
        View root = LayoutInflater.from(c).inflate(R.layout.sheet_info, null);
        ((TextView) root.findViewById(R.id.infoKicker)).setText(kickerRes);
        ((TextView) root.findViewById(R.id.infoTitle)).setText(titleRes);
        TextView text = root.findViewById(R.id.infoBody);
        text.setText(body);
        Ui.script(text, body);
        return root;
    }

    private String aboutBody() {
        String version = versionName();
        return c.getString(R.string.about_body, version)
                + "\n\n" + c.getString(R.string.about_privacy)
                + "\n\n" + c.getString(R.string.about_source)
                + "\n\n" + c.getString(R.string.about_copyright);
    }

    private String versionName() {
        try {
            PackageManager pm = c.getPackageManager();
            return pm.getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "10";
        }
    }

    private void open(View content, String overlayKey) {
        BottomSheetDialog dialog = new BottomSheetDialog(c);
        dialog.setContentView(content);
        Ui.direction(content, host.isPersian());
        Ui.fonts(content);
        try {
            View holder = (View) content.getParent();
            NestedScrollView scroll = content.findViewById(R.id.sheetScroll);
            if (scroll != null) {
                scroll.setPadding(scroll.getPaddingLeft(), Ui.dp(c, 8), scroll.getPaddingRight(), Ui.dp(c, 16));
            }
            if (holder != null) {
                BottomSheetBehavior behavior = BottomSheetBehavior.from(holder);
                behavior.setHideable(false);
                behavior.setSkipCollapsed(true);
                behavior.setFitToContents(true);
                behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
            }
        } catch (Exception ignored) {
        }
        key = overlayKey;
        host.overlay(overlayKey);
        dialog.setOnDismissListener(d -> {
            if (current == dialog) { current = null; key = ""; }
            if (host.isUnlocked()) host.overlay("");
        });
        current = dialog;
        dialog.show();
    }
}
