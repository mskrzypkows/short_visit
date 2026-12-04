package com.socialwrapper.focus;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.test.InstrumentationTestCase;

@SuppressWarnings("deprecation")
public final class ServiceLimitsTest extends InstrumentationTestCase {
    private Context context;
    private SocialPreferences settings;
    private UsageManager usage;

    @Override protected void setUp() throws Exception {
        super.setUp();
        context = new ContextWrapper(getInstrumentation().getTargetContext()) {
            @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                return super.getSharedPreferences("limits_test_" + name, mode);
            }
        };
        context.getSharedPreferences("social_focus", 0).edit().clear()
                .putInt("site", SocialSite.FACEBOOK.id)
                .putString("date", UsageManager.today()).putLong("used", 30_000)
                .putLong("screens", 1000).putInt("dailyScreens", 2)
                .putBoolean("hideSearch", false).commit();
        for (SocialSite site : SocialSite.values()) {
            context.getSharedPreferences("social_focus_" + site.id, 0).edit().clear().commit();
        }
        settings = new SocialPreferences(context);
        usage = new UsageManager(new UsageManager.Listener() {
            @Override public void onUsageChanged() {}
            @Override public void onTimeLimitReached() {}
        });
        usage.selectSite(settings);
    }

    private void select(SocialSite site) {
        settings.setSelectedSite(site);
        usage.selectSite(settings);
    }

    public void testMigrationAndIndependentLimitsSurviveSwitching() {
        assertEquals(SocialSite.FACEBOOK, settings.getSelectedSite());
        assertEquals(60, usage.getResetMinutes());
        assertEquals(1L, usage.getScreensLeft());
        assertEquals(30 * 60_000L - 30_000L, usage.getTimeLeft(0));
        usage.recordScroll(SocialSite.FACEBOOK.id, 100, 100);
        usage.adjustDailyMinutes(-5);
        usage.setResetMinutes(15);
        settings.setBoolean("hideSearch", true);
        select(SocialSite.X);
        assertEquals(2L, usage.getScreensLeft());
        assertEquals(60, usage.getResetMinutes());
        assertEquals(30 * 60_000L, usage.getTimeLeft(0));
        assertFalse(settings.getBoolean("hideSearch", true));
        usage.recordScroll(SocialSite.FACEBOOK.id, 200, 100);
        assertEquals(2L, usage.getScreensLeft());
        usage.setScreenLimitEnabled(false);
        usage.setScreenLimit(9);
        select(SocialSite.FACEBOOK);
        settings = new SocialPreferences(context);
        usage.selectSite(settings);
        assertTrue(usage.isScreensLocked());
        assertEquals(2, usage.getScreenLimit());
        assertEquals(25, usage.getDailyMinutes());
        assertEquals(15, usage.getResetMinutes());
        assertTrue(settings.getBoolean("hideSearch", false));
    }

    public void testExpiredScrollWindowKeepsDailyTime() {
        long now = System.currentTimeMillis();
        settings.forSite(SocialSite.FACEBOOK).edit()
                .putLong("windowStart", now - 61 * 60_000L).putLong("screens", 2000).apply();
        usage.selectSite(settings);
        assertFalse(usage.isScreensLocked());
        assertEquals(2L, usage.getScreensLeft());
        assertEquals(30 * 60_000L - 30_000L, usage.getTimeLeft(0));
        assertEquals(now - 60_000L, settings.forSite(SocialSite.FACEBOOK).getLong("windowStart", 0));
    }
}
