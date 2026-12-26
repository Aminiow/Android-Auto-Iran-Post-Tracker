package com.aminio.iranposttracker;

import android.content.Context;
import android.content.res.Configuration;
import java.util.Locale;

/** Wraps a context so the app language (and therefore RTL/LTR) is deterministic on every API level. */
final class LocaleSupport {

    private LocaleSupport() {}

    static Context wrap(Context base, String language) {
        if (base == null) return null;
        Locale locale = "fa".equals(language) ? new Locale("fa") : Locale.ENGLISH;
        Configuration current = base.getResources().getConfiguration();
        if (locale.equals(current.locale)) return base;
        Configuration copy = new Configuration(current);
        copy.setLocale(locale);
        copy.setLayoutDirection(locale);
        return base.createConfigurationContext(copy);
    }
}
