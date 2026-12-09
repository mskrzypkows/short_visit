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
        panel.addView(label(activity, preferences.getSelectedSite().displayName + " settings", 22, true, activity.getColor(R.color.primary_text)));
        panel.addView(label(activity, "Browsing time resets at local midnight.", 14, false, activity.getColor(R.color.secondary_text)));
        addScreenLimit(activity, panel, usage);
        addResetInterval(activity, panel, usage);
        panel.addView(label(activity, "Minutes per day", 16, true, activity.getColor(R.color.primary_text)));
        panel.addView(minutesStepper(activity, usage));
        panel.addView(label(activity, "Content filters", 22, true, activity.getColor(R.color.primary_text)));
        addSwitch(activity, panel, preferences, "Hide Search and Explore", "hideSearch", listener);
        if (preferences.getSelectedSite().supportsTrendsFilter()) {
            addSwitch(activity, panel, preferences, "Hide Trends and recommendations", "hideTrends", listener);
        }
        addSwitch(activity, panel, preferences, "Hide all videos", "hideVideos", listener);
        addSwitch(activity, panel, preferences, "Block scrolling in full-screen video feeds", "blockVideoScroll", listener);
        String service = preferences.getSelectedSite().displayName;
        Button reset = button(activity, "Reset " + service + " settings");
        reset.setOnClickListener(v -> new AlertDialog.Builder(activity)
                .setTitle("Reset " + service + " settings?")
                .setMessage("Restore the default limits and content filters for " + service + "?")
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton("Reset", (dialog, which) -> {
                    if (reset.isAttachedToWindow()) listener.onResetSettings();
                })
                .show());
        panel.addView(reset);
        Button advanced = button(activity, "Advanced settings");
        advanced.setOnClickListener(v -> listener.onAdvancedSettings());
        panel.addView(advanced);
        Button done = button(activity, "Back to browsing");
        done.setOnClickListener(v -> listener.onClose());
        panel.addView(done);
        panel.addView(label(activity, "Version " + BuildConfig.VERSION_NAME, 14, false, activity.getColor(R.color.secondary_text)));
        Button checkForUpdates = button(activity, "Check for updates");
        checkForUpdates.setOnClickListener(v -> listener.onCheckForUpdates());
        panel.addView(checkForUpdates);
        scroll.addView(panel);
        return scroll;
    }

    static AlertDialog showAdvanced(Activity activity, SocialPreferences preferences) {
        LinearLayout panel = new LinearLayout(activity);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(activity, 24), 0, dp(activity, 24), dp(activity, 12));
        addColorScheme(activity, panel, preferences);
        Switch capture = toggle(activity, "Show Capture test snapshot in main menu",
                preferences.isSnapshotCaptureEnabled());
        capture.setMinHeight(dp(activity, 48));
        capture.setOnCheckedChangeListener((button, checked) -> preferences.setSnapshotCaptureEnabled(checked));
        panel.addView(capture);
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(panel);
        return new AlertDialog.Builder(activity)
                .setTitle("Advanced settings")
                .setView(scroll)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    private static void addColorScheme(Activity activity, LinearLayout panel,
                                       SocialPreferences preferences) {
        Spinner spinner = new Spinner(activity);
        spinner.setId(View.generateViewId());
        TextView title = label(activity, "App color scheme", 18, true, activity.getColor(R.color.primary_text));
        title.setLabelFor(spinner.getId());
        panel.addView(title);
        SocialPreferences.ColorScheme[] schemes = SocialPreferences.ColorScheme.values();
        ArrayAdapter<SocialPreferences.ColorScheme> adapter = new ArrayAdapter<>(activity,
                android.R.layout.simple_spinner_item, schemes);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        spinner.setSelection(preferences.getColorScheme().ordinal());
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int index, long id) {
                if (schemes[index] != preferences.getColorScheme()) {
                    preferences.setColorScheme(schemes[index]);
                    activity.recreate();
                }
            }

            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
        panel.addView(spinner);
    }

    private static void addScreenLimit(Activity activity, LinearLayout panel, UsageManager usage) {
        Switch toggle = toggle(activity, "Limit feed scrolling", usage.isScreenLimitEnabled());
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
                input.setError("Enter a whole number from 1 to 2,147,483,647");
            }
        });
        input.setOnFocusChangeListener((view, focused) -> {
            if (!focused && input.getError() != null) {
                input.setText(Integer.toString(usage.getScreenLimit()));
            }
        });

        TextView title = label(activity, "Feed screens per interval", 16, true, activity.getColor(R.color.primary_text));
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
        String[] labels = {"1 minute", "15 minutes", "30 minutes", "1 hour", "2 hours",
                "4 hours", "8 hours", "24 hours"};
        Spinner spinner = new Spinner(activity);
        spinner.setId(View.generateViewId());
        TextView title = label(activity, "Reset scroll limit every", 16, true, activity.getColor(R.color.primary_text));
        title.setLabelFor(spinner.getId());
        panel.addView(title);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(spinner.getContext(),
                android.R.layout.simple_spinner_item, labels);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        for (int i = 0; i < minutes.length; i++) {
            if (minutes[i] == usage.getResetMinutes()) spinner.setSelection(i);
        }
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int index, long id) {
                if (spinner.isAttachedToWindow() && minutes[index] != usage.getResetMinutes()) {
                    usage.setResetMinutes(minutes[index]);
                }
            }

            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
        panel.addView(spinner);
    }

    private static View minutesStepper(Activity activity, UsageManager usage) {
        LinearLayout row = new LinearLayout(activity);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        TextView valueText = label(activity, usage.getDailyMinutes() + " minutes", 17, true, activity.getColor(R.color.primary_text));
        Button less = button(activity, "−");
        Button more = button(activity, "+");
        less.setOnClickListener(v -> valueText.setText(usage.adjustDailyMinutes(-1) + " minutes"));
        more.setOnClickListener(v -> valueText.setText(usage.adjustDailyMinutes(1) + " minutes"));
        row.addView(less);
        row.addView(valueText, new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(more);
        return row;
    }

    private static void addSwitch(Activity activity, LinearLayout panel, SocialPreferences preferences,
                                  String text, String key, Listener listener) {
        Switch toggle = toggle(activity, text, preferences.filterEnabled(key));
        toggle.setOnCheckedChangeListener((button, checked) -> {
            preferences.setBoolean(key, checked);
            listener.onFilterChanged();
        });
        panel.addView(toggle);
    }

    private static Switch toggle(Activity activity, String text, boolean checked) {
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
