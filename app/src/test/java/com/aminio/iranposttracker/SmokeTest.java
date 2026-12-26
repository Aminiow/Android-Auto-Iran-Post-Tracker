package com.aminio.iranposttracker;

import android.widget.TextView;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.test.core.app.ApplicationProvider;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowLog;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

@RunWith(org.robolectric.RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34)
public class SmokeTest {

    /** A fresh install must land on the passcode scene with the Light theme applied. */
    @Test public void firstLaunchShowsThePasscodeGateInLightTheme() {
        ShadowLog.stream = System.out;
        ApplicationProvider.getApplicationContext().getSharedPreferences("tracker_settings", 0)
                .edit().clear().commit();
        ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class)
                .create().start().resume();
        MainActivity activity = controller.get();
        Screens.idle();
        assertNotNull("lock headline inflated", activity.findViewById(R.id.lockTitle));
        assertEquals(activity.getString(R.string.lock_headline_new),
                ((TextView) activity.findViewById(R.id.lockTitle)).getText().toString());
        assertEquals("light", activity.getSharedPreferences("tracker_settings", 0).getString("theme", "?"));
        assertEquals(AppCompatDelegate.MODE_NIGHT_NO, AppCompatDelegate.getDefaultNightMode());
        controller.pause().stop().destroy();
    }
}
