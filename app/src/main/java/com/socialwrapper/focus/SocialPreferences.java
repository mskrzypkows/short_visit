package com.socialwrapper.focus;

import android.content.Context;
import android.content.SharedPreferences;

final class SocialPreferences {
    static final String[] URLS = {
            "https://x.com/home", "https://www.facebook.com/", "https://www.instagram.com/"
    };
    static final String[] SITES = {"X", "Facebook", "Instagram"};

    private static final String PREFS = "social_focus";
    private final SharedPreferences preferences;

    SocialPreferences(Context context) {
        preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    int getSelectedSite() { return preferences.getInt("site", 0); }

    void setSelectedSite(int site) {
        preferences.edit().putInt("site", site).apply();
    }

    boolean getBoolean(String key, boolean defaultValue) {
        return preferences.getBoolean(key, defaultValue);
    }

    void setBoolean(String key, boolean value) {
        preferences.edit().putBoolean(key, value).apply();
    }

    String filterSettingsJson() {
        return "{search:" + getBoolean("hideSearch", true)
                + ",trends:" + getBoolean("hideTrends", true)
                + ",videos:" + getBoolean("hideVideos", true)
                + ",blockVideoScroll:" + getBoolean("blockVideoScroll", true) + "}";
    }
}
