package com.socialwrapper.focus;

import android.content.SharedPreferences;

final class UsageStore {
    private static final String DATE = "date";
    private static final String USED_MILLIS = "used";
    private static final String SCREENS = "screens";
    private static final String WINDOW_START = "windowStart";
    private static final String LIMIT_PROTECTION = "limitProtection";
    private static final String PENDING_DATE = "pendingLimitChangesDate";
    private static final String PENDING_PROTECTION_OFF = "pendingLimitProtectionOff";

    private final SharedPreferences preferences;

    UsageStore(SharedPreferences preferences) {
        this.preferences = preferences;
    }

    private static String key(UsageLimit limit) {
        switch (limit) {
            case DAILY_MINUTES: return "dailyMinutes";
            case FEED_SCREENS: return "dailyScreens";
            case RESET_MINUTES: return "resetMinutes";
            case FEED_LIMIT_ENABLED: return "screenLimitEnabled";
            default: throw new AssertionError(limit);
        }
    }

    private static String pendingKey(UsageLimit limit) {
        return "pending_" + key(limit);
    }

    void resetUsage() {
        preferences.edit().remove(DATE).remove(USED_MILLIS).remove(SCREENS).remove(WINDOW_START).apply();
    }

    String date() { return preferences.getString(DATE, ""); }
    long usedMillis() { return preferences.getLong(USED_MILLIS, 0); }
    long screensUsed() { return preferences.getLong(SCREENS, 0); }
    long windowStart() { return preferences.getLong(WINDOW_START, 0); }

    void resetDailyTime(String date) {
        preferences.edit().putString(DATE, date).putLong(USED_MILLIS, 0).apply();
    }

    void saveTime(long usedMillis) {
        preferences.edit().putLong(USED_MILLIS, usedMillis).apply();
    }

    void saveScreens(long screensUsed) {
        preferences.edit().putLong(SCREENS, screensUsed).apply();
    }

    void saveWindow(long windowStart, long screensUsed) {
        preferences.edit().putLong(WINDOW_START, windowStart).putLong(SCREENS, screensUsed).apply();
    }

    int getLimit(UsageLimit limit) {
        String key = key(limit);
        if (limit == UsageLimit.FEED_LIMIT_ENABLED) return preferences.getBoolean(key, true) ? 1 : 0;
        return preferences.getInt(key, limit.defaultValue);
    }

    boolean hasPendingLimit(UsageLimit limit) { return preferences.contains(pendingKey(limit)); }

    int getRequestedLimit(UsageLimit limit) {
        return preferences.getInt(pendingKey(limit), getLimit(limit));
    }

    String pendingDate() { return preferences.getString(PENDING_DATE, ""); }
    boolean isLimitProtectionEnabled() { return preferences.getBoolean(LIMIT_PROTECTION, false); }
    boolean isProtectionOffPending() { return preferences.getBoolean(PENDING_PROTECTION_OFF, false); }

    LimitEdits editLimits() {
        return new LimitEdits(preferences.edit());
    }

    static final class LimitEdits {
        private final SharedPreferences.Editor editor;

        private LimitEdits(SharedPreferences.Editor editor) {
            this.editor = editor;
        }

        void setEffective(UsageLimit limit, int value) {
            if (limit == UsageLimit.FEED_LIMIT_ENABLED) editor.putBoolean(key(limit), value != 0);
            else editor.putInt(key(limit), value);
        }

        void setPending(UsageLimit limit, int value) { editor.putInt(pendingKey(limit), value); }
        void clearPending(UsageLimit limit) { editor.remove(pendingKey(limit)); }
        void setPendingDate(String date) { editor.putString(PENDING_DATE, date); }
        void clearPendingDate() { editor.remove(PENDING_DATE); }
        void setProtection(boolean enabled) { editor.putBoolean(LIMIT_PROTECTION, enabled); }

        void setProtectionOffPending(boolean pending) {
            if (pending) editor.putBoolean(PENDING_PROTECTION_OFF, true);
            else editor.remove(PENDING_PROTECTION_OFF);
        }

        void apply() { editor.apply(); }
    }
}
