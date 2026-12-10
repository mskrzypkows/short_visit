package com.socialwrapper.focus;

import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

final class UsageManager {
    private static final long INACTIVE = -1;
    private static final String LIMIT_PROTECTION = "limitProtection";
    private static final String PENDING_DATE = "pendingLimitChangesDate";
    private static final String PENDING_PROTECTION_OFF = "pendingLimitProtectionOff";

    enum Limit {
        DAILY_MINUTES("dailyMinutes", 25),
        FEED_SCREENS("dailyScreens", 50),
        RESET_MINUTES("resetMinutes", 60),
        FEED_LIMIT_ENABLED("screenLimitEnabled", 1);

        private final String key;
        private final int defaultValue;

        Limit(String key, int defaultValue) {
            this.key = key;
            this.defaultValue = defaultValue;
        }

        private String pendingKey() { return "pending_" + key; }

        private int read(SharedPreferences preferences) {
            if (this == FEED_LIMIT_ENABLED) return preferences.getBoolean(key, true) ? 1 : 0;
            return preferences.getInt(key, defaultValue);
        }

        private void write(SharedPreferences.Editor editor, int value) {
            if (this == FEED_LIMIT_ENABLED) editor.putBoolean(key, value != 0);
            else editor.putInt(key, value);
        }
    }

    interface Listener {
        void onUsageChanged();
        void onTimeLimitReached();
    }

    static class Clock {
        long wallMillis() { return System.currentTimeMillis(); }
        long elapsedMillis() { return SystemClock.elapsedRealtime(); }
        TimeZone timeZone() { return TimeZone.getDefault(); }
    }

    private final Clock clock;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Listener listener;
    private SharedPreferences preferences;
    private SocialSite site;
    private long usedMillis;
    private long screensUsed;
    private boolean scrollUsageDirty;
    private long windowStart;
    private boolean countForegroundUse;
    private long foregroundStartedElapsed = INACTIVE;
    private long dayStart;
    private long nextMidnight;
    private TimeZone dayTimeZone;
    private String currentDate;
    private volatile boolean timeLocked;

    private final Runnable updateScrollUsage = this::saveAndReportScrollUsage;
    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            long now = clock.wallMillis();
            if (refreshDayIfNeeded(now) && countForegroundUse) startForegroundTimer();
            refreshScrollWindow(now);
            if (!timeLocked && getTimeLeft(getElapsedForegroundMillis()) == 0) {
                persistTime();
                timeLocked = true;
                listener.onTimeLimitReached();
            }
            listener.onUsageChanged();
            handler.postDelayed(this, 1000);
        }
    };

    UsageManager(Listener listener) {
        this(listener, new Clock());
    }

    UsageManager(Listener listener, Clock clock) {
        this.listener = listener;
        this.clock = clock;
    }

    static String today() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
    }

    synchronized void selectSite(SocialPreferences settings) {
        if (preferences != null) onPause();
        site = settings.getSelectedSite();
        preferences = settings.forSite(site);
        usedMillis = preferences.getLong("used", 0);
        screensUsed = preferences.getLong("screens", 0);
        windowStart = preferences.getLong("windowStart", 0);
        long now = clock.wallMillis();
        refreshDay(now, clock.timeZone());
        refreshScrollWindow(now);
    }

    private boolean refreshDayIfNeeded(long now) {
        TimeZone timeZone = clock.timeZone();
        if (now >= dayStart && now < nextMidnight && timeZone.equals(dayTimeZone)) return false;
        refreshDay(now, timeZone);
        return true;
    }

    private synchronized void refreshDay(long now, TimeZone timeZone) {
        dayTimeZone = timeZone;
        Calendar midnight = Calendar.getInstance(timeZone, Locale.US);
        midnight.setTimeInMillis(now);
        setMidnight(midnight);
        dayStart = midnight.getTimeInMillis();
        SimpleDateFormat localDate = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        localDate.setTimeZone(timeZone);
        currentDate = localDate.format(new Date(now));
        applyPendingLimits(localDate);
        if (!currentDate.equals(preferences.getString("date", ""))) {
            usedMillis = 0;
            if (foregroundStartedElapsed != INACTIVE) {
                // Charge at most the active session and the part of it since local midnight.
                long sinceMidnight = now - dayStart;
                foregroundStartedElapsed = Math.max(foregroundStartedElapsed, clock.elapsedMillis() - sinceMidnight);
            }
            preferences.edit().putString("date", currentDate).putLong("used", 0).apply();
        }
        midnight.add(Calendar.DAY_OF_MONTH, 1);
        setMidnight(midnight);
        nextMidnight = midnight.getTimeInMillis();
        timeLocked = usedMillis >= getDailyMinutes() * 60_000L;
    }

    private static void setMidnight(Calendar calendar) {
        calendar.set(Calendar.HOUR_OF_DAY, 0);
        calendar.set(Calendar.MINUTE, 0);
        calendar.set(Calendar.SECOND, 0);
        calendar.set(Calendar.MILLISECOND, 0);
    }

    private void applyPendingLimits(SimpleDateFormat localDate) {
        String queuedDate = preferences.getString(PENDING_DATE, "");
        if (queuedDate.isEmpty() || currentDate.compareTo(queuedDate) <= 0) return;
        if (preferences.contains(Limit.RESET_MINUTES.pendingKey())) {
            // Reconcile renewals under the old interval through the first midnight after the edit.
            Date queuedDay = localDate.parse(queuedDate, new ParsePosition(0));
            if (queuedDay != null) {
                Calendar cutover = Calendar.getInstance(localDate.getTimeZone(), Locale.US);
                cutover.setTime(queuedDay);
                cutover.add(Calendar.DAY_OF_MONTH, 1);
                setMidnight(cutover);
                long cutoverMillis = cutover.getTimeInMillis();
                if (windowStart != 0 && cutoverMillis >= windowStart) refreshScrollWindow(cutoverMillis);
            }
        }
        SharedPreferences.Editor editor = preferences.edit().remove(PENDING_DATE);
        for (Limit limit : Limit.values()) {
            if (preferences.contains(limit.pendingKey())) {
                limit.write(editor, getRequestedLimit(limit));
                editor.remove(limit.pendingKey());
            }
        }
        if (isProtectionOffPending()) {
            editor.remove(PENDING_PROTECTION_OFF).putBoolean(LIMIT_PROTECTION, false);
        }
        editor.apply();
    }

    private synchronized void refreshScrollWindow(long now) {
        long period = getResetMinutes() * 60_000L;
        if (windowStart == 0 || now < windowStart) {
            windowStart = now;
        } else if (now - windowStart >= period) {
            windowStart = now - (now - windowStart) % period;
            screensUsed = 0;
        } else {
            return;
        }
        preferences.edit().putLong("windowStart", windowStart).putLong("screens", screensUsed).apply();
    }

    void onResume(boolean countForegroundUse) {
        this.countForegroundUse = countForegroundUse;
        long now = clock.wallMillis();
        refreshDay(now, clock.timeZone());
        refreshScrollWindow(now);
        if (countForegroundUse) startForegroundTimer();
        handler.removeCallbacks(ticker);
        handler.post(ticker);
        listener.onUsageChanged();
    }

    private void startForegroundTimer() {
        if (!timeLocked && foregroundStartedElapsed == INACTIVE) {
            foregroundStartedElapsed = clock.elapsedMillis();
        }
    }

    void onPause() {
        handler.removeCallbacks(ticker);
        saveScrollUsage();
        long now = clock.wallMillis();
        refreshDayIfNeeded(now);
        persistTime();
    }

    private void persistTime() {
        usedMillis += getElapsedForegroundMillis();
        foregroundStartedElapsed = INACTIVE;
        preferences.edit().putLong("used", usedMillis).apply();
        timeLocked = usedMillis >= getDailyMinutes() * 60_000L;
    }

    // Return the allowed distance when locking, or -1 to continue scrolling.
    synchronized double recordScroll(int sourceSite, double delta, double viewport) {
        if (sourceSite != site.id) return -1;
        if (timeLocked) return 0;
        if (!isScreenLimitEnabled()) return -1;
        refreshScrollWindow(clock.wallMillis());
        long remaining = getScreenLimit() * 1000L - screensUsed;
        if (remaining <= 0) return 0;
        double height = Math.max(1, viewport);
        long scrolled = Math.max(0, (long) Math.floor(delta / height * 1000));
        if (scrolled == 0) return -1;
        screensUsed += Math.min(remaining, scrolled);
        boolean reachedLimit = scrolled >= remaining;
        if (reachedLimit) {
            handler.removeCallbacks(updateScrollUsage);
            handler.post(updateScrollUsage);
        } else if (!scrollUsageDirty) {
            handler.postDelayed(updateScrollUsage, 250);
        }
        scrollUsageDirty = true;
        return reachedLimit ? remaining * height / 1000 : -1;
    }

    private synchronized void saveScrollUsage() {
        if (!scrollUsageDirty) return;
        handler.removeCallbacks(updateScrollUsage);
        preferences.edit().putLong("screens", screensUsed).apply();
        scrollUsageDirty = false;
    }

    private void saveAndReportScrollUsage() {
        saveScrollUsage();
        listener.onUsageChanged();
    }

    void setScreenLimitEnabled(boolean enabled) {
        setLimit(Limit.FEED_LIMIT_ENABLED, enabled ? 1 : 0);
    }

    void setScreenLimit(int screens) {
        setLimit(Limit.FEED_SCREENS, screens);
    }

    void setResetMinutes(int minutes) {
        setLimit(Limit.RESET_MINUTES, minutes);
    }

    synchronized int adjustDailyMinutes(int amount) {
        refreshDayIfNeeded(clock.wallMillis());
        setLimit(Limit.DAILY_MINUTES, getRequestedLimit(Limit.DAILY_MINUTES) + amount);
        return getDailyMinutes();
    }

    synchronized void setLimit(Limit limit, int value) {
        long now = clock.wallMillis();
        refreshDayIfNeeded(now);
        if (limit != Limit.FEED_LIMIT_ENABLED) value = Math.max(1, value);
        if (limit == Limit.DAILY_MINUTES) value = Math.min(240, value);
        SharedPreferences.Editor editor = preferences.edit();
        changeLimit(editor, limit, value);
        editor.apply();
        limitsChanged(now);
    }

    synchronized void resetLimits() {
        long now = clock.wallMillis();
        refreshDayIfNeeded(now);
        SharedPreferences.Editor editor = preferences.edit();
        for (Limit limit : Limit.values()) changeLimit(editor, limit, limit.defaultValue);
        editor.apply();
        limitsChanged(now);
    }

    private void changeLimit(SharedPreferences.Editor editor, Limit limit, int value) {
        if (getLimit(limit) != value) {
            if (isLimitProtectionEnabled()) {
                editor.putInt(limit.pendingKey(), value);
                markPendingDate(editor);
                return;
            }
            limit.write(editor, value);
        }
        editor.remove(limit.pendingKey());
    }

    private void limitsChanged(long now) {
        refreshScrollWindow(now);
        timeLocked = getTimeLeft(getElapsedForegroundMillis()) == 0;
        listener.onUsageChanged();
    }

    boolean isLimitProtectionEnabled() { return preferences.getBoolean(LIMIT_PROTECTION, false); }
    boolean isProtectionOffPending() { return preferences.getBoolean(PENDING_PROTECTION_OFF, false); }

    synchronized void setLimitProtectionEnabled(boolean enabled) {
        refreshDayIfNeeded(clock.wallMillis());
        SharedPreferences.Editor editor = preferences.edit();
        if (enabled) {
            editor.putBoolean(LIMIT_PROTECTION, true).remove(PENDING_PROTECTION_OFF);
        } else if (isLimitProtectionEnabled()) {
            editor.putBoolean(PENDING_PROTECTION_OFF, true);
            markPendingDate(editor);
        }
        editor.apply();
    }

    private void markPendingDate(SharedPreferences.Editor editor) {
        String queuedDate = preferences.getString(PENDING_DATE, "");
        if (currentDate.compareTo(queuedDate) > 0) editor.putString(PENDING_DATE, currentDate);
    }

    String getCurrentDate() { return currentDate; }
    int getLimit(Limit limit) { return limit.read(preferences); }
    int getRequestedLimit(Limit limit) {
        return preferences.getInt(limit.pendingKey(), getLimit(limit));
    }

    int getDailyMinutes() { return getLimit(Limit.DAILY_MINUTES); }
    int getScreenLimit() { return getLimit(Limit.FEED_SCREENS); }
    int getResetMinutes() { return getLimit(Limit.RESET_MINUTES); }
    boolean isScreenLimitEnabled() { return getLimit(Limit.FEED_LIMIT_ENABLED) != 0; }
    boolean isTimeLocked() { return timeLocked; }
    synchronized boolean isScreensLocked() {
        return isScreenLimitEnabled() && screensUsed >= getScreenLimit() * 1000L;
    }

    long getTimeLeft(long elapsed) {
        return Math.max(0, getDailyMinutes() * 60_000L - usedMillis - elapsed);
    }

    synchronized long getScreensLeft() {
        return Math.max(0, (getScreenLimit() * 1000L - screensUsed + 999) / 1000);
    }

    long getElapsedForegroundMillis() {
        return foregroundStartedElapsed == INACTIVE ? 0 : clock.elapsedMillis() - foregroundStartedElapsed;
    }
}
