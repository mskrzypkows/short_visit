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
    private final SharedPreferences preferences;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Listener listener;
    private long usedMillis;
    private long screensUsed;
    private int dailyMinutes;
    private int dailyScreens;
    private long foregroundStarted;
    private volatile boolean timeLocked;
    private volatile boolean screensLocked;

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

    void refreshDailyState() {
        String today = LocalDate.now().toString();
        if (!today.equals(preferences.getString("date", ""))) {
            preferences.edit().putString("date", today).putLong("used", 0).putLong("screens", 0).apply();
        }
        usedMillis = preferences.getLong("used", 0);
        screensUsed = preferences.getLong("screens", 0);
        dailyMinutes = preferences.getInt("dailyMinutes", 30);
        dailyScreens = preferences.getInt("dailyScreens", 25);
        timeLocked = usedMillis >= dailyMinutes * 60_000L;
        screensLocked = screensUsed >= dailyScreens * 1000L;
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

    synchronized boolean recordScroll(double delta, double viewport) {
        if (screensLocked || timeLocked) return true;
        screensUsed += Math.max(0, (long) Math.floor(delta / Math.max(1, viewport) * 1000));
        screensLocked = screensUsed >= dailyScreens * 1000L;
        long savedScreens = screensUsed;
        handler.post(() -> {
            preferences.edit().putLong("screens", savedScreens).apply();
            listener.onUsageChanged();
        });
        return screensLocked;
    }

    synchronized void adjustLimit(boolean screens, int amount) {
        if (screens) {
            dailyScreens = Math.max(1, Math.min(200, dailyScreens + amount));
            preferences.edit().putInt("dailyScreens", dailyScreens).apply();
        } else {
            dailyMinutes = Math.max(1, Math.min(240, dailyMinutes + amount));
            preferences.edit().putInt("dailyMinutes", dailyMinutes).apply();
        }
        timeLocked = usedMillis >= dailyMinutes * 60_000L;
        screensLocked = screensUsed >= dailyScreens * 1000L;
        listener.onUsageChanged();
    }

    synchronized int getDailyMinutes() { return dailyMinutes; }
    synchronized int getDailyScreens() { return dailyScreens; }
    boolean isTimeLocked() { return timeLocked; }
    boolean isScreensLocked() { return screensLocked; }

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
        if (foregroundStarted > 0) usedMillis += Math.max(0, System.currentTimeMillis() - foregroundStarted);
        foregroundStarted = 0;
        preferences.edit().putLong("used", usedMillis).apply();
        timeLocked = usedMillis >= dailyMinutes * 60_000L;
        listener.onUsageChanged();
    }
}
