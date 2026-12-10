package com.socialwrapper.focus;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.test.InstrumentationTestCase;

import java.util.Calendar;
import java.util.Locale;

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
                .putLong("screens", 1000).putInt("dailyScreens", 2).putInt("dailyMinutes", 30)
                .putBoolean("hideTrends", true).putBoolean("hideSearch", false).commit();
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

    public void testFreshServiceDefaults() {
        context.getSharedPreferences("social_focus", 0).edit().clear().commit();
        for (SocialSite site : SocialSite.values()) settings.forSite(site).edit().clear().commit();
        settings = new SocialPreferences(context);
        for (SocialSite site : SocialSite.values()) {
            select(site);
            assertTrue(usage.isScreenLimitEnabled());
            assertEquals(50L, usage.getScreensLeft());
            assertEquals(60, usage.getResetMinutes());
            assertEquals(25, usage.getDailyMinutes());
            assertFalse(settings.filterEnabled("hideSearch"));
            assertFalse(settings.filterEnabled("hideTrends"));
            assertFalse(settings.filterEnabled("hideVideos"));
            assertTrue(settings.filterEnabled("blockVideoScroll"));
        }
    }

    public void testSnapshotMenuPreferenceIsGlobalAndPersists() {
        assertFalse(settings.isSnapshotCaptureEnabled());
        settings.setSnapshotCaptureEnabled(true);
        select(SocialSite.X);
        settings.resetServiceSettings();
        settings = new SocialPreferences(context);
        assertTrue(settings.isSnapshotCaptureEnabled());
        settings.setSnapshotCaptureEnabled(false);
        assertFalse(new SocialPreferences(context).isSnapshotCaptureEnabled());
    }

    public void testAppLanguageFollowsPolishSystemAndFallsBackToEnglish() {
        Locale polish = Locale.forLanguageTag("pl");
        assertEquals(SocialPreferences.AppLanguage.SYSTEM, settings.getAppLanguage());
        assertEquals(polish, settings.getAppLanguage().resolve(Locale.forLanguageTag("pl-PL")));
        assertEquals(Locale.ENGLISH, settings.getAppLanguage().resolve(Locale.FRENCH));
    }

    public void testAppLanguageOverrideSurvivesServiceResetAndCanFollowSystemAgain() {
        Locale polish = Locale.forLanguageTag("pl");
        settings.setAppLanguage(SocialPreferences.AppLanguage.POLISH);
        select(SocialSite.X);
        settings.resetServiceSettings();
        settings = new SocialPreferences(context);
        assertEquals(polish, settings.getAppLanguage().resolve(Locale.ENGLISH));

        settings.setAppLanguage(SocialPreferences.AppLanguage.ENGLISH);
        assertEquals(Locale.ENGLISH, new SocialPreferences(context).getAppLanguage().resolve(polish));
        settings.setAppLanguage(SocialPreferences.AppLanguage.SYSTEM);
        assertEquals(polish, new SocialPreferences(context).getAppLanguage().resolve(polish));
    }

    public void testPolishSettingsAndPluralResources() {
        Configuration configuration = new Configuration();
        configuration.setLocale(Locale.forLanguageTag("pl"));
        Context polish = context.createConfigurationContext(configuration);
        assertEquals("Ustawienia zaawansowane", polish.getString(R.string.advanced_settings));
        assertEquals("1 minuta", polish.getResources().getQuantityString(R.plurals.minutes, 1, 1));
        assertEquals("2 minuty", polish.getResources().getQuantityString(R.plurals.minutes, 2, 2));
        assertEquals("12 minut", polish.getResources().getQuantityString(R.plurals.minutes, 12, 12));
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
        assertFalse(settings.filterEnabled("hideSearch"));
        assertTrue(settings.filterEnabled("hideTrends"));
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
        assertTrue(settings.filterEnabled("hideSearch"));
    }

    public void testResetRestoresOnlySelectedServiceSettings() {
        settings.setColorScheme(SocialPreferences.ColorScheme.DARK);
        usage.setScreenLimitEnabled(false);
        usage.setResetMinutes(15);
        settings.setBoolean("hideSearch", true);
        settings.setBoolean("hideVideos", true);
        settings.setBoolean("blockVideoScroll", false);

        settings.resetServiceSettings();
        settings = new SocialPreferences(context);
        usage.selectSite(settings);
        assertEquals(SocialSite.FACEBOOK, settings.getSelectedSite());
        assertTrue(usage.isScreenLimitEnabled());
        assertEquals(50, usage.getScreenLimit());
        assertEquals(49L, usage.getScreensLeft());
        assertEquals(60, usage.getResetMinutes());
        assertEquals(25 * 60_000L - 30_000L, usage.getTimeLeft(0));
        assertFalse(settings.filterEnabled("hideSearch"));
        assertFalse(settings.filterEnabled("hideTrends"));
        assertFalse(settings.filterEnabled("hideVideos"));
        assertTrue(settings.filterEnabled("blockVideoScroll"));
        assertEquals(SocialPreferences.ColorScheme.DARK, settings.getColorScheme());

        select(SocialSite.X);
        assertEquals(2, usage.getScreenLimit());
        assertEquals(30, usage.getDailyMinutes());
        assertTrue(settings.filterEnabled("hideTrends"));
    }

    private static class TestClock extends UsageManager.Clock {
        long wall;
        long elapsed;

        TestClock(int hour, int minute, int second) {
            Calendar local = Calendar.getInstance();
            local.set(2024, Calendar.JANUARY, 15, hour, minute, second);
            local.set(Calendar.MILLISECOND, 0);
            wall = local.getTimeInMillis();
        }

        @Override long wallMillis() { return wall; }
        @Override long elapsedMillis() { return elapsed; }
    }

    private UsageManager startSession(TestClock clock) {
        UsageManager session = new UsageManager(new UsageManager.Listener() {
            @Override public void onUsageChanged() {}
            @Override public void onTimeLimitReached() {}
        }, clock);
        session.selectSite(settings);
        session.onResume(true);
        return session;
    }

    public void testClockChangesDuringSession() throws Throwable {
        runTestOnUiThread(() -> {
            TestClock clock = new TestClock(12, 0, 0);
            UsageManager session = startSession(clock);
            try {
                clock.wall += 3_600_000;
                clock.elapsed += 2_000;
                assertEquals(2_000L, session.getElapsedForegroundMillis());
                clock.wall -= 7_200_000;
                clock.elapsed += 3_000;
                assertEquals(5_000L, session.getElapsedForegroundMillis());
            } finally {
                session.onPause();
            }
            assertEquals(5_000L, settings.forSite(settings.getSelectedSite()).getLong("used", -1));
        });
    }

    public void testActiveSessionAcrossLocalMidnight() throws Throwable {
        runTestOnUiThread(() -> {
            TestClock clock = new TestClock(23, 59, 58);
            UsageManager session = startSession(clock);
            clock.wall += 5_000;
            clock.elapsed += 5_000;
            session.onPause();
            assertEquals(3_000L, settings.forSite(settings.getSelectedSite()).getLong("used", -1));
        });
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
