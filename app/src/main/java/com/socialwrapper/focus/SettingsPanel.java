package com.socialwrapper.focus;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

final class SettingsPanel {
    interface Listener {
        void onLimitChanged(boolean screens, int amount);
        void onFilterChanged();
        void onClose();
    }

    private SettingsPanel() {}

    static ScrollView create(Activity activity, SocialPreferences preferences,
                             int dailyScreens, int dailyMinutes, Listener listener) {
        ScrollView scroll = new ScrollView(activity);
        LinearLayout panel = new LinearLayout(activity);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(activity, 20), dp(activity, 12), dp(activity, 20), dp(activity, 28));
        panel.setBackgroundColor(Color.rgb(16, 17, 26));
        panel.addView(label(activity, "Daily limits", 22, true, Color.WHITE));
        panel.addView(label(activity, "Limits are shared across all three sites and reset at local midnight.", 14, false, Color.LTGRAY));
        panel.addView(label(activity, "Feed screens per day", 16, true, Color.WHITE));
        panel.addView(stepper(activity, dailyScreens, true, listener));
        panel.addView(label(activity, "Minutes per day", 16, true, Color.WHITE));
        panel.addView(stepper(activity, dailyMinutes, false, listener));
        panel.addView(label(activity, "Content filters", 22, true, Color.WHITE));
        addSwitch(activity, panel, preferences, "Hide Search and Explore", "hideSearch", true, listener);
        addSwitch(activity, panel, preferences, "Hide Trends and recommendations", "hideTrends", true, listener);
        addSwitch(activity, panel, preferences, "Hide all videos", "hideVideos", true, listener);
        addSwitch(activity, panel, preferences, "Block scrolling in full-screen video feeds", "blockVideoScroll", true, listener);
        Button done = button(activity, "Back to browsing");
        done.setOnClickListener(v -> listener.onClose());
        panel.addView(done);
        panel.addView(label(activity, "Version " + BuildConfig.VERSION_NAME, 14, false, Color.LTGRAY));
        scroll.addView(panel);
        return scroll;
    }

    private static View stepper(Activity activity, int value, boolean screens, Listener listener) {
        LinearLayout row = new LinearLayout(activity);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        TextView valueText = label(activity, screens ? value + " screens" : value + " minutes", 17, true, Color.WHITE);
        int[] currentValue = {value};
        Button less = button(activity, "−");
        Button more = button(activity, "+");
        less.setOnClickListener(v -> {
            currentValue[0] = Math.max(1, currentValue[0] - 1);
            listener.onLimitChanged(screens, -1);
            valueText.setText(screens ? currentValue[0] + " screens" : currentValue[0] + " minutes");
        });
        more.setOnClickListener(v -> {
            currentValue[0] = Math.min(screens ? 200 : 240, currentValue[0] + 1);
            listener.onLimitChanged(screens, 1);
            valueText.setText(screens ? currentValue[0] + " screens" : currentValue[0] + " minutes");
        });
        row.addView(less);
        row.addView(valueText, new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(more);
        return row;
    }

    private static void addSwitch(Activity activity, LinearLayout panel, SocialPreferences preferences,
                                  String text, String key, boolean defaultValue, Listener listener) {
        Switch toggle = new Switch(activity);
        toggle.setText(text);
        toggle.setTextColor(Color.WHITE);
        toggle.setTextSize(15);
        toggle.setChecked(preferences.getBoolean(key, defaultValue));
        toggle.setOnCheckedChangeListener((button, checked) -> {
            preferences.setBoolean(key, checked);
            listener.onFilterChanged();
        });
        panel.addView(toggle);
    }

    private static TextView label(Activity activity, String text, int size, boolean bold, int color) {
        TextView view = new TextView(activity);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        view.setPadding(0, dp(activity, 8), dp(activity, 8), dp(activity, 8));
        return view;
    }

    private static Button button(Activity activity, String text) {
        Button view = new Button(activity);
        view.setText(text);
        view.setAllCaps(false);
        view.setTextColor(Color.WHITE);
        view.setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.rgb(99, 91, 255)));
        return view;
    }

    private static int dp(Activity activity, int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }
}
