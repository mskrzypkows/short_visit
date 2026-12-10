package com.socialwrapper.focus;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Spinner;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

final class SettingsPanel {
    private interface ChoiceListener {
        void onSelected(int index);
    }

    interface Listener {
        void onFilterChanged();
        void onAdvancedSettings();
        void onCheckForUpdates();
        void onResetSettings();
        void onClose();
    }

    private SettingsPanel() {}

    static ScrollView create(Activity activity, SocialPreferences preferences, UsageManager usage,
                             Listener listener) {
        ScrollView scroll = new ScrollView(activity);
        LinearLayout panel = new LinearLayout(activity);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(activity, 20), dp(activity, 12), dp(activity, 20), dp(activity, 28));
        panel.setBackgroundColor(activity.getColor(R.color.surface));
        String service = preferences.getSelectedSite().displayName;
        panel.addView(label(activity, activity.getString(R.string.service_settings, service), 22, true, activity.getColor(R.color.primary_text)));
        panel.addView(label(activity, activity.getString(R.string.browsing_time_resets), 14, false, activity.getColor(R.color.secondary_text)));
        addScreenLimit(activity, panel, usage);
        addResetInterval(activity, panel, usage);
        panel.addView(label(activity, activity.getString(R.string.minutes_per_day), 16, true, activity.getColor(R.color.primary_text)));
        panel.addView(minutesStepper(activity, usage));
        panel.addView(label(activity, activity.getString(R.string.content_filters), 22, true, activity.getColor(R.color.primary_text)));
        addSwitch(activity, panel, preferences, R.string.hide_search, "hideSearch", listener);
        if (preferences.getSelectedSite().supportsTrendsFilter()) {
            addSwitch(activity, panel, preferences, R.string.hide_trends, "hideTrends", listener);
        }
        addSwitch(activity, panel, preferences, R.string.hide_videos, "hideVideos", listener);
        addSwitch(activity, panel, preferences, R.string.block_video_scroll, "blockVideoScroll", listener);
        Button reset = button(activity, activity.getString(R.string.reset_service_settings, service));
        reset.setOnClickListener(v -> new AlertDialog.Builder(activity)
                .setTitle(activity.getString(R.string.reset_service_settings_title, service))
                .setMessage(activity.getString(R.string.reset_service_settings_message, service))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.reset, (dialog, which) -> {
                    if (reset.isAttachedToWindow()) listener.onResetSettings();
                })
                .show());
        panel.addView(reset);
        Button advanced = button(activity, activity.getString(R.string.advanced_settings));
        advanced.setOnClickListener(v -> listener.onAdvancedSettings());
        panel.addView(advanced);
        Button done = button(activity, activity.getString(R.string.back_to_browsing));
        done.setOnClickListener(v -> listener.onClose());
        panel.addView(done);
        panel.addView(label(activity, activity.getString(R.string.version, BuildConfig.VERSION_NAME), 14, false, activity.getColor(R.color.secondary_text)));
        Button checkForUpdates = button(activity, activity.getString(R.string.check_for_updates));
        checkForUpdates.setOnClickListener(v -> listener.onCheckForUpdates());
        panel.addView(checkForUpdates);
        scroll.addView(panel);
        return scroll;
    }

    static AlertDialog showAdvanced(Activity activity, SocialPreferences preferences) {
        LinearLayout panel = new LinearLayout(activity);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(activity, 24), 0, dp(activity, 24), dp(activity, 12));
        addLanguage(activity, panel, preferences);
        addColorScheme(activity, panel, preferences);
        Switch capture = toggle(activity, R.string.snapshot_show_in_menu,
                preferences.isSnapshotCaptureEnabled());
        capture.setMinHeight(dp(activity, 48));
        capture.setOnCheckedChangeListener((button, checked) -> preferences.setSnapshotCaptureEnabled(checked));
        panel.addView(capture);
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(panel);
        return new AlertDialog.Builder(activity)
                .setTitle(R.string.advanced_settings)
                .setView(scroll)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    private static void addLanguage(Activity activity, LinearLayout panel, SocialPreferences preferences) {
        SocialPreferences.AppLanguage[] languages = SocialPreferences.AppLanguage.values();
        String[] labels = new String[languages.length];
        for (int i = 0; i < languages.length; i++) labels[i] = activity.getString(languages[i].label);
        addChoices(activity, panel, R.string.app_language, 18, labels,
                preferences.getAppLanguage().ordinal(), index -> {
                    if (languages[index] != preferences.getAppLanguage()) {
                        preferences.setAppLanguage(languages[index]);
                        activity.recreate();
                    }
                });
    }

    private static void addColorScheme(Activity activity, LinearLayout panel, SocialPreferences preferences) {
        SocialPreferences.ColorScheme[] schemes = SocialPreferences.ColorScheme.values();
        String[] labels = new String[schemes.length];
        for (int i = 0; i < schemes.length; i++) labels[i] = activity.getString(schemes[i].label);
        addChoices(activity, panel, R.string.app_color_scheme, 18, labels,
                preferences.getColorScheme().ordinal(), index -> {
                    if (schemes[index] != preferences.getColorScheme()) {
                        preferences.setColorScheme(schemes[index]);
                        activity.recreate();
                    }
                });
    }

    private static void addChoices(Activity activity, LinearLayout panel, int titleRes, int titleSize,
                                   String[] labels, int selected, ChoiceListener listener) {
        Spinner spinner = new Spinner(activity);
        spinner.setId(View.generateViewId());
        TextView title = label(activity, activity.getString(titleRes), titleSize, true,
                activity.getColor(R.color.primary_text));
        title.setLabelFor(spinner.getId());
        panel.addView(title);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(activity,
                android.R.layout.simple_spinner_item, labels);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        spinner.setSelection(selected);
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int index, long id) {
                if (spinner.isAttachedToWindow()) listener.onSelected(index);
            }

            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
        panel.addView(spinner);
    }

    private static void addScreenLimit(Activity activity, LinearLayout panel, UsageManager usage) {
        Switch toggle = toggle(activity, R.string.limit_feed_scrolling, usage.isScreenLimitEnabled());
        toggle.setOnCheckedChangeListener((button, checked) -> usage.setScreenLimitEnabled(checked));
        panel.addView(toggle);

        EditText input = new EditText(activity);
        input.setId(View.generateViewId());
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setSelectAllOnFocus(true);
        input.setTextColor(activity.getColor(R.color.primary_text));
        input.setText(Integer.toString(usage.getScreenLimit()));
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {}

            @Override public void afterTextChanged(Editable text) {
                try {
                    int screens = Integer.parseInt(text.toString());
                    if (screens > 0) {
                        usage.setScreenLimit(screens);
                        input.setError(null);
                        return;
                    }
                } catch (NumberFormatException ignored) {
                    // Keep the last valid value while the field is empty or out of range.
                }
                input.setError(activity.getString(R.string.invalid_screen_count));
            }
        });
        input.setOnFocusChangeListener((view, focused) -> {
            if (!focused && input.getError() != null) {
                input.setText(Integer.toString(usage.getScreenLimit()));
            }
        });

        TextView title = label(activity, activity.getString(R.string.feed_screens_per_interval), 16, true, activity.getColor(R.color.primary_text));
        title.setLabelFor(input.getId());
        panel.addView(title);

        LinearLayout row = new LinearLayout(activity);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        Button less = button(activity, "−");
        Button more = button(activity, "+");
        less.setOnClickListener(v -> input.setText(Integer.toString(Math.max(1, usage.getScreenLimit() - 1))));
        more.setOnClickListener(v -> {
            int screens = usage.getScreenLimit();
            if (screens < Integer.MAX_VALUE) input.setText(Integer.toString(screens + 1));
        });
        row.addView(less);
        row.addView(input, new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(more);
        panel.addView(row);
    }

    private static void addResetInterval(Activity activity, LinearLayout panel, UsageManager usage) {
        int[] minutes = {1, 15, 30, 60, 120, 240, 480, 1440};
        String[] labels = new String[minutes.length];
        int selected = 0;
        for (int i = 0; i < minutes.length; i++) {
            labels[i] = minutes[i] < 60 ? quantity(activity, R.plurals.minutes, minutes[i])
                    : quantity(activity, R.plurals.hours, minutes[i] / 60);
            if (minutes[i] == usage.getResetMinutes()) selected = i;
        }
        addChoices(activity, panel, R.string.reset_scroll_limit_every, 16, labels, selected, index -> {
            if (minutes[index] != usage.getResetMinutes()) {
                usage.setResetMinutes(minutes[index]);
            }
        });
    }

    private static View minutesStepper(Activity activity, UsageManager usage) {
        LinearLayout row = new LinearLayout(activity);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        TextView valueText = label(activity, quantity(activity, R.plurals.minutes, usage.getDailyMinutes()),
                17, true, activity.getColor(R.color.primary_text));
        Button less = button(activity, "−");
        Button more = button(activity, "+");
        less.setOnClickListener(v -> valueText.setText(quantity(activity, R.plurals.minutes, usage.adjustDailyMinutes(-1))));
        more.setOnClickListener(v -> valueText.setText(quantity(activity, R.plurals.minutes, usage.adjustDailyMinutes(1))));
        row.addView(less);
        row.addView(valueText, new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(more);
        return row;
    }

    private static String quantity(Activity activity, int resource, int amount) {
        return activity.getResources().getQuantityString(resource, amount, amount);
    }

    private static void addSwitch(Activity activity, LinearLayout panel, SocialPreferences preferences,
                                  int text, String key, Listener listener) {
        Switch toggle = toggle(activity, text, preferences.filterEnabled(key));
        toggle.setOnCheckedChangeListener((button, checked) -> {
            preferences.setBoolean(key, checked);
            listener.onFilterChanged();
        });
        panel.addView(toggle);
    }

    private static Switch toggle(Activity activity, int text, boolean checked) {
        Switch toggle = new Switch(activity);
        toggle.setText(text);
        toggle.setTextColor(activity.getColor(R.color.primary_text));
        toggle.setTextSize(15);
        toggle.setChecked(checked);
        return toggle;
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
