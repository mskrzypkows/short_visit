package com.socialwrapper.focus;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Locale;

final class SocialPreferences {
    enum ColorScheme {
        SYSTEM(R.string.follow_system), LIGHT(R.string.color_light), DARK(R.string.color_dark);

        final int label;
        ColorScheme(int label) { this.label = label; }
    }

    enum AppLanguage {
        SYSTEM(R.string.follow_system), ENGLISH(R.string.language_english), POLISH(R.string.language_polish);

        private static final Locale POLISH_LOCALE = Locale.forLanguageTag("pl");

        final int label;
        AppLanguage(int label) { this.label = label; }

        Locale resolve(Locale systemLocale) {
            return this == POLISH || (this == SYSTEM && POLISH_LOCALE.getLanguage().equals(systemLocale.getLanguage()))
                    ? POLISH_LOCALE : Locale.ENGLISH;
        }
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
                if (global.contains(key)) editor.putBoolean(key, global.getBoolean(key, false));
            }
            for (String key : new String[]{"dailyMinutes", "dailyScreens"}) {
                if (global.contains(key)) editor.putInt(key, global.getInt(key, 0));
            }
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

    AppLanguage getAppLanguage() {
        String saved = global.getString("appLanguage", AppLanguage.SYSTEM.name());
        for (AppLanguage language : AppLanguage.values()) {
            if (language.name().equals(saved)) return language;
        }
        return AppLanguage.SYSTEM;
    }

    void setAppLanguage(AppLanguage language) {
        global.edit().putString("appLanguage", language.name()).apply();
    }

    boolean isSnapshotCaptureEnabled() {
        return global.getBoolean("snapshotCaptureEnabled", false);
    }

    void setSnapshotCaptureEnabled(boolean enabled) {
        global.edit().putBoolean("snapshotCaptureEnabled", enabled).apply();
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

    void resetServiceSettings() {
        profile.edit().remove("dailyMinutes").remove("dailyScreens").remove("resetMinutes")
                .remove("screenLimitEnabled").remove("hideSearch").remove("hideTrends")
                .remove("hideVideos").remove("blockVideoScroll").apply();
    }

    boolean filterEnabled(String key) {
        return profile.getBoolean(key, "blockVideoScroll".equals(key));
    }

    void setBoolean(String key, boolean value) {
        profile.edit().putBoolean(key, value).apply();
    }

    String filterSettingsJson() {
        return "{search:" + filterEnabled("hideSearch")
                + ",trends:" + filterEnabled("hideTrends")
                + ",videos:" + filterEnabled("hideVideos")
                + ",blockVideoScroll:" + filterEnabled("blockVideoScroll") + "}";
    }
}
