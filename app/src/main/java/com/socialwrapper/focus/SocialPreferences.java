package com.socialwrapper.focus;

import android.content.Context;
import android.content.SharedPreferences;

final class SocialPreferences {
    enum ColorScheme {
        SYSTEM("Follow system"), LIGHT("Light"), DARK("Dark");

        final String label;
        ColorScheme(String label) { this.label = label; }
        @Override public String toString() { return label; }
    }

    private final Context context;
    private final SharedPreferences global;
    private SocialSite selectedSite;
    private SharedPreferences profile;

    SocialPreferences(Context context) {
        this.context = context;
        global = context.getSharedPreferences("social_focus", Context.MODE_PRIVATE);
        selectedSite = SocialSite.X;
        for (SocialSite site : SocialSite.values()) {
            if (site.id == global.getInt("site", 0)) selectedSite = site;
        }
        for (SocialSite site : SocialSite.values()) {
            SharedPreferences prefs = forSite(site);
            if (prefs.contains("initialized")) continue;
            SharedPreferences.Editor editor = prefs.edit();
            for (String key : new String[]{"hideSearch", "hideTrends", "hideVideos",
                    "blockVideoScroll", "screenLimitEnabled"}) {
                editor.putBoolean(key, global.getBoolean(key, true));
            }
            editor.putInt("dailyMinutes", global.getInt("dailyMinutes", 30));
            editor.putInt("dailyScreens", global.getInt("dailyScreens", 25));
            if (site == selectedSite) {
                editor.putString("date", global.getString("date", ""));
                editor.putLong("used", global.getLong("used", 0));
                if (UsageManager.today().equals(global.getString("date", ""))) {
                    editor.putLong("screens", global.getLong("screens", 0));
                }
            }
            editor.putBoolean("initialized", true).apply();
        }
        profile = forSite(selectedSite);
    }

    ColorScheme getColorScheme() {
        String saved = global.getString("colorScheme", ColorScheme.SYSTEM.name());
        for (ColorScheme scheme : ColorScheme.values()) {
            if (scheme.name().equals(saved)) return scheme;
        }
        return ColorScheme.SYSTEM;
    }

    void setColorScheme(ColorScheme scheme) {
        global.edit().putString("colorScheme", scheme.name()).apply();
    }

    SharedPreferences forSite(SocialSite site) {
        return context.getSharedPreferences("social_focus_" + site.id, Context.MODE_PRIVATE);
    }

    SocialSite getSelectedSite() { return selectedSite; }

    void setSelectedSite(SocialSite site) {
        selectedSite = site;
        profile = forSite(site);
        global.edit().putInt("site", site.id).apply();
    }

    boolean getBoolean(String key, boolean defaultValue) {
        return profile.getBoolean(key, defaultValue);
    }

    void setBoolean(String key, boolean value) {
        profile.edit().putBoolean(key, value).apply();
    }

    String filterSettingsJson() {
        return "{search:" + getBoolean("hideSearch", true)
                + ",trends:" + getBoolean("hideTrends", true)
                + ",videos:" + getBoolean("hideVideos", true)
                + ",blockVideoScroll:" + getBoolean("blockVideoScroll", true) + "}";
    }
}
