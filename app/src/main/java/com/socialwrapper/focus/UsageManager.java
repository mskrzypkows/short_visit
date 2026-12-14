package com.socialwrapper.focus;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.util.TimeZone;

final class UsageManager {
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
    private final DailyUsage dailyUsage = new DailyUsage();
    private final ScrollBudget scrollBudget = new ScrollBudget();
    private UsageStore store;
    private SocialSite site;
    private boolean scrollUsageDirty;
    private boolean countForegroundUse;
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

    synchronized void selectSite(SocialPreferences settings) {
        if (store != null) onPause();
        site = settings.getSelectedSite();
        store = settings.usageStore(site);
        dailyUsage.restore(store.usedMillis());
        scrollBudget.restore(store.windowStart(), store.screensUsed());
        long now = clock.wallMillis();
        refreshDay(now, clock.timeZone());
        refreshScrollWindow(now);
    }

    private boolean refreshDayIfNeeded(long now) {
        TimeZone timeZone = clock.timeZone();
        if (dailyUsage.isCurrentDay(now, timeZone)) return false;
        refreshDay(now, timeZone);
        return true;
    }

    private synchronized void refreshDay(long now, TimeZone timeZone) {
        boolean resetDailyTime = dailyUsage.refreshDay(now, timeZone, store.date(), clock.elapsedMillis());
        applyPendingLimits(timeZone);
        if (resetDailyTime) store.resetDailyTime(getCurrentDate());
        timeLocked = getTimeLeft(0) == 0;
    }

    private void applyPendingLimits(TimeZone timeZone) {
        String queuedDate = store.pendingDate();
        if (queuedDate.isEmpty() || getCurrentDate().compareTo(queuedDate) <= 0) return;
        if (store.hasPendingLimit(UsageLimit.RESET_MINUTES)) {
            // Reconcile renewals under the old interval through the first midnight after the edit.
            Long cutover = DailyUsage.midnightAfter(queuedDate, timeZone);
            long start = scrollBudget.windowStart();
            if (cutover != null && start != 0 && cutover >= start) refreshScrollWindow(cutover);
        }
        UsageStore.LimitEdits edits = store.editLimits();
        edits.clearPendingDate();
        for (UsageLimit limit : UsageLimit.values()) {
            if (store.hasPendingLimit(limit)) {
                edits.setEffective(limit, getRequestedLimit(limit));
                edits.clearPending(limit);
            }
        }
        if (isProtectionOffPending()) {
            edits.setProtectionOffPending(false);
            edits.setProtection(false);
        }
        edits.apply();
    }

    private synchronized void refreshScrollWindow(long now) {
        if (scrollBudget.refresh(now, getResetMinutes())) {
            store.saveWindow(scrollBudget.windowStart(), scrollBudget.screensUsed());
        }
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
        if (!timeLocked) dailyUsage.start(clock.elapsedMillis());
    }

    void onPause() {
        handler.removeCallbacks(ticker);
        saveScrollUsage();
        refreshDayIfNeeded(clock.wallMillis());
        persistTime();
    }

    private void persistTime() {
        store.saveTime(dailyUsage.stop(clock.elapsedMillis()));
        timeLocked = getTimeLeft(0) == 0;
    }

    synchronized double recordScroll(int sourceSite, double delta, double viewport) {
        if (sourceSite != site.id) return -1;
        if (timeLocked) return 0;
        if (!isScreenLimitEnabled()) return -1;
        refreshScrollWindow(clock.wallMillis());
        long previous = scrollBudget.screensUsed();
        double allowed = scrollBudget.record(getScreenLimit(), delta, viewport);
        if (scrollBudget.screensUsed() != previous) {
            if (allowed >= 0) {
                handler.removeCallbacks(updateScrollUsage);
                handler.post(updateScrollUsage);
            } else if (!scrollUsageDirty) {
                handler.postDelayed(updateScrollUsage, 250);
            }
            scrollUsageDirty = true;
        }
        return allowed;
    }

    private synchronized void saveScrollUsage() {
        if (!scrollUsageDirty) return;
        handler.removeCallbacks(updateScrollUsage);
        store.saveScreens(scrollBudget.screensUsed());
        scrollUsageDirty = false;
    }

    private void saveAndReportScrollUsage() {
        saveScrollUsage();
        listener.onUsageChanged();
    }

    void setScreenLimitEnabled(boolean enabled) {
        setLimit(UsageLimit.FEED_LIMIT_ENABLED, enabled ? 1 : 0);
    }

    void setScreenLimit(int screens) {
        setLimit(UsageLimit.FEED_SCREENS, screens);
    }

    void setResetMinutes(int minutes) {
        setLimit(UsageLimit.RESET_MINUTES, minutes);
    }

    synchronized int adjustDailyMinutes(int amount) {
        refreshDayIfNeeded(clock.wallMillis());
        setLimit(UsageLimit.DAILY_MINUTES, getRequestedLimit(UsageLimit.DAILY_MINUTES) + amount);
        return getDailyMinutes();
    }

    private synchronized void setLimit(UsageLimit limit, int value) {
        long now = clock.wallMillis();
        refreshDayIfNeeded(now);
        if (limit != UsageLimit.FEED_LIMIT_ENABLED) value = Math.max(1, value);
        if (limit == UsageLimit.DAILY_MINUTES) value = Math.min(240, value);
        UsageStore.LimitEdits edits = store.editLimits();
        changeLimit(edits, limit, value);
        edits.apply();
        limitsChanged(now);
    }

    synchronized void resetLimits() {
        long now = clock.wallMillis();
        refreshDayIfNeeded(now);
        UsageStore.LimitEdits edits = store.editLimits();
        for (UsageLimit limit : UsageLimit.values()) changeLimit(edits, limit, limit.defaultValue);
        edits.apply();
        limitsChanged(now);
    }

    private void changeLimit(UsageStore.LimitEdits edits, UsageLimit limit, int value) {
        if (getLimit(limit) != value) {
            if (isLimitProtectionEnabled()) {
                edits.setPending(limit, value);
                markPendingDate(edits);
                return;
            }
            edits.setEffective(limit, value);
        }
        edits.clearPending(limit);
    }

    private void limitsChanged(long now) {
        refreshScrollWindow(now);
        timeLocked = getTimeLeft(getElapsedForegroundMillis()) == 0;
        listener.onUsageChanged();
    }

    boolean isLimitProtectionEnabled() { return store.isLimitProtectionEnabled(); }
    boolean isProtectionOffPending() { return store.isProtectionOffPending(); }

    synchronized void setLimitProtectionEnabled(boolean enabled) {
        refreshDayIfNeeded(clock.wallMillis());
        UsageStore.LimitEdits edits = store.editLimits();
        if (enabled) {
            edits.setProtection(true);
            edits.setProtectionOffPending(false);
        } else if (isLimitProtectionEnabled()) {
            edits.setProtectionOffPending(true);
            markPendingDate(edits);
        }
        edits.apply();
    }

    private void markPendingDate(UsageStore.LimitEdits edits) {
        if (getCurrentDate().compareTo(store.pendingDate()) > 0) edits.setPendingDate(getCurrentDate());
    }

    String getCurrentDate() { return dailyUsage.currentDate(); }
    int getLimit(UsageLimit limit) { return store.getLimit(limit); }
    int getRequestedLimit(UsageLimit limit) { return store.getRequestedLimit(limit); }

    int getDailyMinutes() { return getLimit(UsageLimit.DAILY_MINUTES); }
    int getScreenLimit() { return getLimit(UsageLimit.FEED_SCREENS); }
    int getResetMinutes() { return getLimit(UsageLimit.RESET_MINUTES); }
    boolean isScreenLimitEnabled() { return getLimit(UsageLimit.FEED_LIMIT_ENABLED) != 0; }
    boolean isTimeLocked() { return timeLocked; }

    synchronized boolean isScreensLocked() {
        return isScreenLimitEnabled() && scrollBudget.isExhausted(getScreenLimit());
    }

    long getTimeLeft(long elapsed) {
        return dailyUsage.remaining(getDailyMinutes(), elapsed);
    }

    synchronized long getScreensLeft() {
        return scrollBudget.screensLeft(getScreenLimit());
    }

    long getElapsedForegroundMillis() {
        return dailyUsage.elapsed(clock.elapsedMillis());
    }
}
