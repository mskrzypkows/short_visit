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

final class SettingsPanel extends ScrollView {
    private static final int[] RESET_MINUTES = {1, 15, 30, 60, 120, 240, 480, 1440};
    private static final String[] RESET_LABELS = {"1 minute", "15 minutes", "30 minutes",
            "1 hour", "2 hours", "4 hours", "8 hours", "24 hours"};

    interface Listener {
        void onFilterChanged();
        void onAdvancedSettings();
        void onCheckForUpdates();
        void onResetSettings();
        void onClose();
    }

    private final Activity activity;
    private final UsageManager usage;
    private final LinearLayout limitControls;
    private String renderedDate;
    private AlertDialog limitDialog;
    private boolean restoringProtectionSwitch;

    SettingsPanel(Activity activity, SocialPreferences preferences, UsageManager usage, Listener listener) {
        super(activity);
        this.activity = activity;
        this.usage = usage;
        LinearLayout panel = new LinearLayout(activity);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(activity, 20), dp(activity, 12), dp(activity, 20), dp(activity, 28));
        panel.setBackgroundColor(activity.getColor(R.color.surface));
        panel.addView(label(activity, preferences.getSelectedSite().displayName + " settings", 22, true, activity.getColor(R.color.primary_text)));
        panel.addView(label(activity, "Browsing time resets at local midnight.", 14, false, activity.getColor(R.color.secondary_text)));
        limitControls = new LinearLayout(activity);
        limitControls.setOrientation(LinearLayout.VERTICAL);
        panel.addView(limitControls);
        renderLimits();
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
                .setMessage("Restore the default limits and content filters for " + service + "?"
                        + (usage.isLimitProtectionEnabled()
                        ? " The default limits will take effect at local midnight." : ""))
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
        addView(panel);
    }

    void refreshLimitsIfDayChanged() {
        if (!usage.getCurrentDate().equals(renderedDate)) renderLimits();
    }

    @Override protected void onDetachedFromWindow() {
        if (limitDialog != null) limitDialog.dismiss();
        super.onDetachedFromWindow();
    }

    private void renderLimits() {
        renderedDate = usage.getCurrentDate();
        limitControls.removeAllViews();
        addFeedLimitSwitch();
        addScreenLimit();
        addResetInterval();
        addMinutesStepper();
        addLimitProtection();
    }

    private void addFeedLimitSwitch() {
        UsageManager.Limit limit = UsageManager.Limit.FEED_LIMIT_ENABLED;
        Switch scrolling = toggle(activity, "Limit feed scrolling", usage.getRequestedLimit(limit) != 0);
        limitControls.addView(scrolling);
        TextView status = addPendingStatus();
        updatePendingStatus(status, limit, usage.isScreenLimitEnabled() ? "on" : "off");
        scrolling.setOnCheckedChangeListener((view, checked) -> {
            usage.setScreenLimitEnabled(checked);
            updatePendingStatus(status, limit, usage.isScreenLimitEnabled() ? "on" : "off");
        });
    }

    private void addLimitProtection() {
        boolean enabled = usage.isLimitProtectionEnabled();
        boolean pendingOff = usage.isProtectionOffPending();
        Switch protection = toggle(activity, "Delay limit changes until midnight", enabled && !pendingOff);
        protection.setMinHeight(dp(activity, 48));
        protection.setOnCheckedChangeListener((view, checked) -> {
            if (restoringProtectionSwitch) return;
            if (!checked) {
                usage.setLimitProtectionEnabled(false);
                renderLimits();
                return;
            }
            restoringProtectionSwitch = true;
            protection.setChecked(false);
            restoringProtectionSwitch = false;
            limitDialog = new AlertDialog.Builder(activity)
                    .setTitle(pendingOff ? "Keep delaying limit changes?" : "Delay limit changes until midnight?")
                    .setMessage("For this service, changes to browsing minutes, feed screens, the scroll reset "
                            + "interval, and whether feed scrolling is limited all take effect at local midnight. "
                            + (pendingOff ? "Keeping it on cancels the scheduled turn-off."
                            : "Turning off this setting also takes effect at local midnight."))
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(pendingOff ? "Keep on" : "Turn on", (dialog, which) -> {
                        usage.setLimitProtectionEnabled(true);
                        renderLimits();
                    })
                    .show();
        });
        limitControls.addView(protection);
        if (pendingOff) addStatus("Protection is on today and turns off at local midnight.");
    }

    private void addStatus(String text) {
        limitControls.addView(label(activity, text, 14, false, activity.getColor(R.color.secondary_text)));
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

    private void addScreenLimit() {
        UsageManager.Limit limit = UsageManager.Limit.FEED_SCREENS;
        EditText input = new EditText(activity);
        input.setId(View.generateViewId());
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setSelectAllOnFocus(true);
        input.setTextColor(activity.getColor(R.color.primary_text));
        input.setText(Integer.toString(usage.getRequestedLimit(limit)));

        TextView title = label(activity, "Feed screens per interval", 16, true, activity.getColor(R.color.primary_text));
        title.setLabelFor(input.getId());
        limitControls.addView(title);

        LinearLayout row = new LinearLayout(activity);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        Button less = button(activity, "−");
        Button more = button(activity, "+");
        less.setOnClickListener(v -> input.setText(Integer.toString(Math.max(1, usage.getRequestedLimit(limit) - 1))));
        more.setOnClickListener(v -> {
            int screens = usage.getRequestedLimit(limit);
            if (screens < Integer.MAX_VALUE) input.setText(Integer.toString(screens + 1));
        });
        row.addView(less);
        row.addView(input, new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(more);
        limitControls.addView(row);
        TextView status = addPendingStatus();
        updatePendingStatus(status, limit, usage.getScreenLimit() + " screens");

        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {}

            @Override public void afterTextChanged(Editable text) {
                try {
                    int screens = Integer.parseInt(text.toString());
                    if (screens > 0) {
                        usage.setScreenLimit(screens);
                        updatePendingStatus(status, limit, usage.getScreenLimit() + " screens");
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
                input.setText(Integer.toString(usage.getRequestedLimit(limit)));
            }
        });
    }

    private void addResetInterval() {
        UsageManager.Limit limit = UsageManager.Limit.RESET_MINUTES;
        Spinner spinner = new Spinner(activity);
        spinner.setId(View.generateViewId());
        TextView title = label(activity, "Reset scroll limit every", 16, true, activity.getColor(R.color.primary_text));
        title.setLabelFor(spinner.getId());
        limitControls.addView(title);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(spinner.getContext(),
                android.R.layout.simple_spinner_item, RESET_LABELS);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        int selected = intervalIndex(usage.getRequestedLimit(limit));
        if (selected >= 0) spinner.setSelection(selected);
        limitControls.addView(spinner);
        TextView status = addPendingStatus();
        updatePendingStatus(status, limit, intervalLabel(usage.getResetMinutes()));
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int index, long id) {
                if (spinner.isAttachedToWindow() && RESET_MINUTES[index] != usage.getRequestedLimit(limit)) {
                    usage.setResetMinutes(RESET_MINUTES[index]);
                    updatePendingStatus(status, limit, intervalLabel(usage.getResetMinutes()));
                }
            }

            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
    }

    private static int intervalIndex(int minutes) {
        for (int i = 0; i < RESET_MINUTES.length; i++) {
            if (RESET_MINUTES[i] == minutes) return i;
        }
        return -1;
    }

    private static String intervalLabel(int minutes) {
        int index = intervalIndex(minutes);
        return index >= 0 ? RESET_LABELS[index] : minutes + " minutes";
    }

    private void addMinutesStepper() {
        UsageManager.Limit limit = UsageManager.Limit.DAILY_MINUTES;
        limitControls.addView(label(activity, "Minutes per day", 16, true, activity.getColor(R.color.primary_text)));
        LinearLayout row = new LinearLayout(activity);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        TextView valueText = label(activity, usage.getRequestedLimit(limit) + " minutes", 17, true,
                activity.getColor(R.color.primary_text));
        Button less = button(activity, "−");
        Button more = button(activity, "+");
        row.addView(less);
        row.addView(valueText, new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(more);
        limitControls.addView(row);
        TextView status = addPendingStatus();
        updatePendingStatus(status, limit, usage.getDailyMinutes() + " minutes");
        less.setOnClickListener(v -> adjustMinutes(-1, valueText, status));
        more.setOnClickListener(v -> adjustMinutes(1, valueText, status));
    }

    private void adjustMinutes(int amount, TextView valueText, TextView status) {
        UsageManager.Limit limit = UsageManager.Limit.DAILY_MINUTES;
        usage.adjustDailyMinutes(amount);
        valueText.setText(usage.getRequestedLimit(limit) + " minutes");
        updatePendingStatus(status, limit, usage.getDailyMinutes() + " minutes");
    }

    private TextView addPendingStatus() {
        TextView status = label(activity, "", 14, false, activity.getColor(R.color.secondary_text));
        limitControls.addView(status);
        return status;
    }

    private void updatePendingStatus(TextView status, UsageManager.Limit limit, String currentValue) {
        boolean pending = usage.getRequestedLimit(limit) != usage.getLimit(limit);
        status.setVisibility(pending ? View.VISIBLE : View.GONE);
        if (pending) status.setText("Currently " + currentValue + ". Change takes effect at local midnight.");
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
