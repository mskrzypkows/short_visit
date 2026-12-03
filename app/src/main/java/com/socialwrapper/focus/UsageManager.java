package com.socialwrapper.focus;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import java.time.LocalDate;

final class UsageManager {
    interface Listener {
        void onUsageChanged();
        void onTimeLimitReached();
    }

    private static final String PREFS = "social_focus";
    private static final long SCROLL_SAVE_DELAY_MS = 250;
    private final SharedPreferences preferences;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Listener listener;
    private long usedMillis;
    private long screensUsed;
    private boolean scrollUsageDirty;
    private int dailyMinutes;
    private int dailyScreens;
    private boolean screenLimitEnabled;
    private long foregroundStarted;
    private volatile boolean timeLocked;

    private final Runnable updateScrollUsage = this::saveAndReportScrollUsage;

    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            if (foregroundStarted == 0) return;
            if (remainingMillis() <= 0) {
                persistUsage();
                timeLocked = true;
                listener.onTimeLimitReached();
                return;
            }
            listener.onUsageChanged();
            handler.postDelayed(this, 1000);
        }
    };

    UsageManager(Context context, Listener listener) {
        this.preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        this.listener = listener;
    }

    void initialize(boolean resetDailyUsage) {
        if (resetDailyUsage) resetDailyUsage();
        refreshDailyState();
    }

    synchronized void refreshDailyState() {
        saveScrollUsage();
        String today = LocalDate.now().toString();
        if (!today.equals(preferences.getString("date", ""))) {
            preferences.edit().putString("date", today).putLong("used", 0).putLong("screens", 0).apply();
        }
        usedMillis = preferences.getLong("used", 0);
        screensUsed = preferences.getLong("screens", 0);
        dailyMinutes = preferences.getInt("dailyMinutes", 30);
        dailyScreens = preferences.getInt("dailyScreens", 25);
        screenLimitEnabled = preferences.getBoolean("screenLimitEnabled", true);
        timeLocked = usedMillis >= dailyMinutes * 60_000L;
    }

    private void resetDailyUsage() {
        preferences.edit().putString("date", LocalDate.now().toString())
                .putLong("used", 0).putLong("screens", 0).apply();
    }

    void onResume(boolean countForegroundUse) {
        refreshDailyState();
        if (countForegroundUse && !timeLocked) startTimer();
        listener.onUsageChanged();
    }

    void onPause() {
        handler.removeCallbacks(ticker);
        persistUsage();
    }

    void pauseForSettings() {
        handler.removeCallbacks(ticker);
        persistUsage();
    }

    void resumeAfterSettings() {
        if (!timeLocked) startTimer();
    }

    private void startTimer() {
        foregroundStarted = System.currentTimeMillis();
        handler.removeCallbacks(ticker);
        handler.post(ticker);
    }

    // Return the allowed distance when locking, or -1 to continue scrolling.
    synchronized double recordScroll(double delta, double viewport) {
        if (timeLocked) return 0;
        if (!screenLimitEnabled) return -1;
        long remaining = dailyScreens * 1000L - screensUsed;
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
            handler.postDelayed(updateScrollUsage, SCROLL_SAVE_DELAY_MS);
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

    synchronized void setDailyScreens(int screens) {
        dailyScreens = Math.max(1, screens);
        preferences.edit().putInt("dailyScreens", dailyScreens).apply();
        listener.onUsageChanged();
    }

    synchronized int adjustDailyMinutes(int amount) {
        dailyMinutes = Math.max(1, Math.min(240, dailyMinutes + amount));
        preferences.edit().putInt("dailyMinutes", dailyMinutes).apply();
        timeLocked = usedMillis >= dailyMinutes * 60_000L;
        listener.onUsageChanged();
        return dailyMinutes;
    }

    synchronized int getDailyMinutes() { return dailyMinutes; }
    synchronized int getDailyScreens() { return dailyScreens; }
    synchronized boolean isScreenLimitEnabled() { return screenLimitEnabled; }
    boolean isTimeLocked() { return timeLocked; }
    synchronized boolean isScreensLocked() {
        return screenLimitEnabled && screensUsed >= dailyScreens * 1000L;
    }

    long getTimeLeft(long elapsed) {
        return Math.max(0, dailyMinutes * 60_000L - usedMillis - elapsed);
    }

    synchronized long getScreensLeft() {
        return Math.max(0, (dailyScreens * 1000L - screensUsed + 999) / 1000);
    }

    long getElapsedForegroundMillis() {
        return foregroundStarted == 0 ? 0 : Math.max(0, System.currentTimeMillis() - foregroundStarted);
    }

    private long remainingMillis() {
        return dailyMinutes * 60_000L - usedMillis - getElapsedForegroundMillis();
    }

    private void persistUsage() {
        saveScrollUsage();
        if (foregroundStarted > 0) usedMillis += Math.max(0, System.currentTimeMillis() - foregroundStarted);
        foregroundStarted = 0;
        preferences.edit().putLong("used", usedMillis).apply();
        timeLocked = usedMillis >= dailyMinutes * 60_000L;
        listener.onUsageChanged();
    }
}
