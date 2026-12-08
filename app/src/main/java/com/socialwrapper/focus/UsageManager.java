package com.socialwrapper.focus;

import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;

final class UsageManager {
    private static final long INACTIVE = -1;

    interface Listener {
        void onUsageChanged();
        void onTimeLimitReached();
    }

    static class Clock {
        long wallMillis() { return System.currentTimeMillis(); }
        long elapsedMillis() { return SystemClock.elapsedRealtime(); }
    }

    private final Clock clock;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Listener listener;
    private SharedPreferences preferences;
    private SocialSite site;
    private long usedMillis;
    private long screensUsed;
    private boolean scrollUsageDirty;
    private int dailyMinutes;
    private int screenLimit;
    private int resetMinutes;
    private long windowStart;
    private boolean screenLimitEnabled;
    private long foregroundStartedElapsed = INACTIVE;
    private long dayStart;
    private long nextMidnight;
    private volatile boolean timeLocked;

    private final Runnable updateScrollUsage = this::saveAndReportScrollUsage;
    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            long now = clock.wallMillis();
            if (now < dayStart || now >= nextMidnight) {
                refreshDay(now);
                startForegroundTimer();
            }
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
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new java.util.Date());
    }

    synchronized void selectSite(SocialPreferences settings) {
        if (preferences != null) onPause();
        site = settings.getSelectedSite();
        preferences = settings.forSite(site);
        usedMillis = preferences.getLong("used", 0);
        screensUsed = preferences.getLong("screens", 0);
        dailyMinutes = preferences.getInt("dailyMinutes", 25);
        screenLimit = preferences.getInt("dailyScreens", 50);
        resetMinutes = preferences.getInt("resetMinutes", 60);
        windowStart = preferences.getLong("windowStart", 0);
        screenLimitEnabled = preferences.getBoolean("screenLimitEnabled", true);
        long now = clock.wallMillis();
        refreshDay(now);
        refreshScrollWindow(now);
    }

    private void refreshDay(long now) {
        Calendar midnight = Calendar.getInstance();
        midnight.setTimeInMillis(now);
        midnight.set(Calendar.HOUR_OF_DAY, 0);
        midnight.set(Calendar.MINUTE, 0);
        midnight.set(Calendar.SECOND, 0);
        midnight.set(Calendar.MILLISECOND, 0);
        dayStart = midnight.getTimeInMillis();
        String date = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(midnight.getTime());
        if (!date.equals(preferences.getString("date", ""))) {
            usedMillis = 0;
            if (foregroundStartedElapsed != INACTIVE) {
                // Charge at most the active session and the part of it since local midnight.
                long sinceMidnight = now - dayStart;
                foregroundStartedElapsed = Math.max(foregroundStartedElapsed, clock.elapsedMillis() - sinceMidnight);
            }
            preferences.edit().putString("date", date).putLong("used", 0).apply();
        }
        midnight.add(Calendar.DAY_OF_MONTH, 1);
        nextMidnight = midnight.getTimeInMillis();
        timeLocked = usedMillis >= dailyMinutes * 60_000L;
    }

    private synchronized void refreshScrollWindow(long now) {
        long period = resetMinutes * 60_000L;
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
        long now = clock.wallMillis();
        refreshDay(now);
        refreshScrollWindow(now);
        if (countForegroundUse) {
            startForegroundTimer();
            handler.removeCallbacks(ticker);
            handler.post(ticker);
        }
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
        if (now < dayStart || now >= nextMidnight) refreshDay(now);
        persistTime();
    }

    private void persistTime() {
        usedMillis += getElapsedForegroundMillis();
        foregroundStartedElapsed = INACTIVE;
        preferences.edit().putLong("used", usedMillis).apply();
        timeLocked = usedMillis >= dailyMinutes * 60_000L;
    }

    // Return the allowed distance when locking, or -1 to continue scrolling.
    synchronized double recordScroll(int sourceSite, double delta, double viewport) {
        if (sourceSite != site.id) return -1;
        if (timeLocked) return 0;
        if (!screenLimitEnabled) return -1;
        refreshScrollWindow(clock.wallMillis());
        long remaining = screenLimit * 1000L - screensUsed;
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

    synchronized void setScreenLimitEnabled(boolean enabled) {
        screenLimitEnabled = enabled;
        preferences.edit().putBoolean("screenLimitEnabled", enabled).apply();
        listener.onUsageChanged();
    }

    synchronized void setScreenLimit(int screens) {
        screenLimit = Math.max(1, screens);
        preferences.edit().putInt("dailyScreens", screenLimit).apply();
        listener.onUsageChanged();
    }

    synchronized void setResetMinutes(int minutes) {
        resetMinutes = Math.max(1, minutes);
        preferences.edit().putInt("resetMinutes", resetMinutes).apply();
        refreshScrollWindow(clock.wallMillis());
        listener.onUsageChanged();
    }

    int adjustDailyMinutes(int amount) {
        dailyMinutes = Math.max(1, Math.min(240, dailyMinutes + amount));
        preferences.edit().putInt("dailyMinutes", dailyMinutes).apply();
        timeLocked = usedMillis >= dailyMinutes * 60_000L;
        listener.onUsageChanged();
        return dailyMinutes;
    }

    int getDailyMinutes() { return dailyMinutes; }
    int getScreenLimit() { return screenLimit; }
    int getResetMinutes() { return resetMinutes; }
    boolean isScreenLimitEnabled() { return screenLimitEnabled; }
    boolean isTimeLocked() { return timeLocked; }
    synchronized boolean isScreensLocked() {
        return screenLimitEnabled && screensUsed >= screenLimit * 1000L;
    }

    long getTimeLeft(long elapsed) {
        return Math.max(0, dailyMinutes * 60_000L - usedMillis - elapsed);
    }

    synchronized long getScreensLeft() {
        return Math.max(0, (screenLimit * 1000L - screensUsed + 999) / 1000);
    }

    long getElapsedForegroundMillis() {
        return foregroundStartedElapsed == INACTIVE ? 0 : clock.elapsedMillis() - foregroundStartedElapsed;
    }
}
