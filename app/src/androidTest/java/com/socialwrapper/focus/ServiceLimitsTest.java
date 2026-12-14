package com.socialwrapper.focus;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.test.InstrumentationTestCase;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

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
                .putInt("site", SocialSite.FACEBOOK.id).commit();
        settings = new SocialPreferences(context);
        for (SocialSite site : SocialSite.values()) {
            settings.forSite(site).edit().clear().commit();
        }
        settings.forSite(SocialSite.FACEBOOK).edit()
                .putString("date", today()).putLong("used", 30_000).putLong("screens", 1000)
                .putInt("dailyScreens", 2).putInt("dailyMinutes", 30).putBoolean("hideTrends", true).commit();
        settings.forSite(SocialSite.X).edit()
                .putInt("dailyScreens", 2).putInt("dailyMinutes", 30).putBoolean("hideTrends", true).commit();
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
            assertFalse(usage.isLimitProtectionEnabled());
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
        settings.resetFilters();
        usage.resetLimits();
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
        settings.resetFilters();
        usage.resetLimits();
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

    public void testIndependentLimitsSurviveSwitching() {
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

        settings.resetFilters();
        usage.resetLimits();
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

    public void testEmulatorUsageResetKeepsSettingsForEveryService() {
        String date = today();
        for (SocialSite site : SocialSite.values()) {
            settings.forSite(site).edit().putString("date", date).putLong("used", 30_000)
                    .putLong("screens", 1000).putLong("windowStart", 100_000)
                    .putBoolean("hideVideos", true).putBoolean("limitProtection", true)
                    .putInt("dailyMinutes", 30).putInt("pending_dailyMinutes", 40)
                    .putString("pendingLimitChangesDate", date).apply();
        }

        settings.resetUsage();

        for (SocialSite site : SocialSite.values()) {
            SharedPreferences profile = settings.forSite(site);
            assertFalse(profile.contains("date"));
            assertFalse(profile.contains("used"));
            assertFalse(profile.contains("screens"));
            assertFalse(profile.contains("windowStart"));
            assertTrue(profile.getBoolean("hideVideos", false));
            assertTrue(profile.getBoolean("limitProtection", false));
            assertEquals(30, profile.getInt("dailyMinutes", 0));
            assertEquals(40, profile.getInt("pending_dailyMinutes", 0));
            assertEquals(date, profile.getString("pendingLimitChangesDate", ""));
        }
    }

    private static String today() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
    }

    private static class TestClock extends UsageManager.Clock {
        long wall;
        long elapsed;
        TimeZone zone;

        TestClock(int hour, int minute, int second) {
            this(hour, minute, second, TimeZone.getDefault());
        }

        TestClock(int hour, int minute, int second, TimeZone zone) {
            this.zone = zone;
            Calendar local = Calendar.getInstance(zone);
            local.set(2024, Calendar.JANUARY, 15, hour, minute, second);
            local.set(Calendar.MILLISECOND, 0);
            wall = local.getTimeInMillis();
        }

        @Override long wallMillis() { return wall; }
        @Override long elapsedMillis() { return elapsed; }
        @Override TimeZone timeZone() { return zone; }
    }

    private UsageManager startSession(TestClock clock) {
        UsageManager session = managerFor(clock);
        session.onResume(true);
        return session;
    }

    private UsageManager managerFor(TestClock clock) {
        UsageManager session = new UsageManager(new UsageManager.Listener() {
            @Override public void onUsageChanged() {}
            @Override public void onTimeLimitReached() {}
        }, clock);
        session.selectSite(settings);
        return session;
    }

    public void testLimitProtectionQueuesEveryEditAcrossServiceSwitchAndRestart() {
        TestClock clock = new TestClock(23, 59, 59);
        settings.forSite(SocialSite.FACEBOOK).edit().putLong("screens", 0).apply();
        UsageManager session = managerFor(clock);
        UsageManager otherSession = managerFor(clock);
        otherSession.setScreenLimit(46);
        session.setLimitProtectionEnabled(true);
        session.adjustDailyMinutes(12);
        assertEquals(30, session.getDailyMinutes());
        assertEquals(42, session.getRequestedLimit(UsageLimit.DAILY_MINUTES));

        session.adjustDailyMinutes(5);
        session.setScreenLimit(47);
        session.setResetMinutes(15);
        session.setScreenLimitEnabled(false);
        assertEquals(30, session.getDailyMinutes());
        assertEquals(46, session.getScreenLimit());
        assertEquals(60, session.getResetMinutes());
        assertTrue(session.isScreenLimitEnabled());
        assertEquals(46 * 60.0, session.recordScroll(SocialSite.FACEBOOK.id, 48 * 60, 60), 0.0);

        session.setResetMinutes(120);
        assertEquals(60, session.getResetMinutes());
        assertEquals(120, session.getRequestedLimit(UsageLimit.RESET_MINUTES));
        session.setScreenLimitEnabled(true);
        assertEquals(1, session.getRequestedLimit(UsageLimit.FEED_LIMIT_ENABLED));
        session.onPause();

        settings.setSelectedSite(SocialSite.X);
        session.selectSite(settings);
        assertFalse(session.isLimitProtectionEnabled());
        session.setResetMinutes(30);
        assertEquals(30, session.getResetMinutes());

        settings.setSelectedSite(SocialSite.FACEBOOK);
        session.onPause();
        settings = new SocialPreferences(context);
        session = managerFor(clock);
        assertTrue(session.isLimitProtectionEnabled());
        assertEquals(30, session.getDailyMinutes());
        assertEquals(46, session.getScreenLimit());
        assertEquals(47, session.getRequestedLimit(UsageLimit.FEED_SCREENS));

        clock.wall += 1_000;
        session = managerFor(clock);
        assertEquals(47, session.getDailyMinutes());
        assertEquals(47, session.getScreenLimit());
        assertEquals(120, session.getResetMinutes());
        assertTrue(session.isScreenLimitEnabled());
        session.setResetMinutes(15);
        assertEquals(120, session.getResetMinutes());
        assertEquals(15, session.getRequestedLimit(UsageLimit.RESET_MINUTES));
    }

    public void testResetAndProtectionOffRespectWaitingPeriod() throws Throwable {
        runTestOnUiThread(() -> {
            TestClock clock = new TestClock(23, 59, 59);
            UsageManager session = managerFor(clock);
            session.setResetMinutes(120);
            session.setScreenLimitEnabled(false);
            session.setLimitProtectionEnabled(true);
            session.resetLimits();
            assertEquals(30, session.getDailyMinutes());
            assertEquals(2, session.getScreenLimit());
            assertEquals(50, session.getRequestedLimit(UsageLimit.FEED_SCREENS));
            assertEquals(120, session.getResetMinutes());
            assertFalse(session.isScreenLimitEnabled());

            session.setLimitProtectionEnabled(false);
            assertTrue(session.isLimitProtectionEnabled());
            assertTrue(session.isProtectionOffPending());
            session.setLimitProtectionEnabled(true);
            assertFalse(session.isProtectionOffPending());
            session.setLimitProtectionEnabled(false);
            session.setScreenLimit(10);
            assertEquals(2, session.getScreenLimit());

            clock.wall += 1_000;
            session.onResume(false);
            try {
                assertEquals(25, session.getDailyMinutes());
                assertEquals(10, session.getScreenLimit());
                assertEquals(60, session.getResetMinutes());
                assertTrue(session.isScreenLimitEnabled());
                assertFalse(session.isLimitProtectionEnabled());
                assertFalse(session.isProtectionOffPending());
                assertEquals(0L, session.getElapsedForegroundMillis());
                session.setScreenLimit(12);
                assertEquals(12, session.getScreenLimit());
            } finally {
                session.onPause();
            }
        });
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

    public void testQueuedIntervalHonorsRenewalBeforeMidnight() {
        TestClock clock = new TestClock(22, 10, 0);
        long windowStart = clock.wall - 5 * 60_000L;
        queueLongerInterval(clock, windowStart);

        clock.wall += 130 * 60_000L;
        UsageManager session = managerFor(clock);
        assertEquals(1440, session.getResetMinutes());
        assertEquals(2L, session.getScreensLeft());
        assertEquals(windowStart + 60 * 60_000L,
                settings.forSite(SocialSite.FACEBOOK).getLong("windowStart", 0));
    }

    public void testQueuedIntervalDoesNotCountOldRenewalAfterMidnight() {
        TestClock clock = new TestClock(23, 50, 0);
        long windowStart = clock.wall - 20 * 60_000L;
        queueLongerInterval(clock, windowStart);

        clock.wall += 130 * 60_000L;
        UsageManager session = managerFor(clock);
        assertEquals(1440, session.getResetMinutes());
        assertTrue(session.isScreensLocked());
        assertEquals(windowStart, settings.forSite(SocialSite.FACEBOOK).getLong("windowStart", 0));
    }

    private void queueLongerInterval(TestClock clock, long windowStart) {
        settings.forSite(SocialSite.FACEBOOK).edit()
                .putLong("windowStart", windowStart).putLong("screens", 2000).apply();
        UsageManager session = managerFor(clock);
        assertTrue(session.isScreensLocked());
        session.setLimitProtectionEnabled(true);
        session.setResetMinutes(1440);
        session.onPause();
    }

    public void testResumedSessionAppliesQueuedLimitAfterTimeZoneChange() throws Throwable {
        TestClock clock = new TestClock(23, 30, 0, TimeZone.getTimeZone("UTC"));
        UsageManager session = managerFor(clock);
        try {
            runTestOnUiThread(() -> {
                session.onResume(false);
                session.setLimitProtectionEnabled(true);
                session.setScreenLimit(46);
                assertEquals(2, session.getScreenLimit());
                clock.zone = TimeZone.getTimeZone("GMT+01:00");
            });
            getInstrumentation().waitForIdleSync();
            runTestOnUiThread(() -> {
                assertEquals("2024-01-16", session.getCurrentDate());
                assertEquals(46, session.getScreenLimit());
            });
        } finally {
            runTestOnUiThread(session::onPause);
        }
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
