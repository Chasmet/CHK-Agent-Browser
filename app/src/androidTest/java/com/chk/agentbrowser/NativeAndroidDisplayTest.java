package com.chk.agentbrowser;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.view.View;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public final class NativeAndroidDisplayTest {
    @Test public void packageNamesNeverReachShellWithInjectedArguments() {
        assertTrue(NativeDisplayMcp.validPackage("com.google.android.youtube"));
        assertTrue(NativeDisplayMcp.validPackage("com.zhiliaoapp.musically"));
        assertFalse(NativeDisplayMcp.validPackage("com.test; reboot"));
        assertFalse(NativeDisplayMcp.validPackage("com.test/path"));
        assertFalse(NativeDisplayMcp.validPackage("com.test\nreboot"));
        assertFalse(NativeDisplayMcp.validPackage(""));
        assertFalse(NativeDisplayMcp.validPackage(null));
    }

    @Test public void launcherOpensClassicDirectlyWithoutChooser() throws Exception {
        Instrumentation instrument = InstrumentationRegistry.getInstrumentation();
        Context app = instrument.getTargetContext();
        Intent launch = app.getPackageManager().getLaunchIntentForPackage(app.getPackageName());
        assertNotNull(launch);
        assertNotNull(launch.getComponent());
        assertEquals(MainActivity.class.getName(),
                app.getPackageManager().getActivityInfo(launch.getComponent(), 0).targetActivity);
        Activity browser = instrument.startActivitySync(launch);
        try {
            assertTrue(browser instanceof MainActivity);
            instrument.runOnMainSync(() -> {
                assertNotNull(browser.findViewById(R.id.web_container));
                assertNotNull(browser.findViewById(R.id.address));
            });
        } finally {
            instrument.runOnMainSync(browser::finish);
        }
    }

    @Test public void integratedAndroidRemainsAvailableInSettingsWithoutQemu() {
        Instrumentation instrument = InstrumentationRegistry.getInstrumentation();
        Context app = instrument.getTargetContext();
        org.junit.Assume.assumeTrue(app.getResources().getBoolean(R.bool.chk_native_display_supported));
        Intent intent = new Intent(app, SettingsActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        Instrumentation.ActivityMonitor nativeMonitor =
                instrument.addMonitor(NativeAndroidActivity.class.getName(), null, false);
        Activity launcher = instrument.startActivitySync(intent);
        try {
            View nativeButton = launcher.findViewById(R.id.settings_native_android);
            assertNotNull(nativeButton);
            instrument.runOnMainSync(nativeButton::performClick);
            Activity nativeScreen = nativeMonitor.waitForActivityWithTimeout(8000);
            assertNotNull(nativeScreen);
            try {
                instrument.runOnMainSync(() -> {
                    assertNotNull(nativeScreen.findViewById(R.id.native_screen));
                    assertNotNull(nativeScreen.findViewById(R.id.native_shizuku));
                    assertNotNull(nativeScreen.findViewById(R.id.native_apps));
                    assertNotNull(nativeScreen.findViewById(R.id.native_agent));
                });
            } finally {
                instrument.runOnMainSync(nativeScreen::finish);
            }
        } finally {
            instrument.runOnMainSync(launcher::finish);
            instrument.removeMonitor(nativeMonitor);
        }
    }
}
