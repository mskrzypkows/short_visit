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
        String service = preferences.getSelectedSite().displayName;
        panel.addView(label(activity, activity.getString(R.string.service_settings, service), 22, true, activity.getColor(R.color.primary_text)));
        panel.addView(label(activity, activity.getString(R.string.browsing_time_resets), 14, false, activity.getColor(R.color.secondary_text)));
        limitControls = new LinearLayout(activity);
        limitControls.setOrientation(LinearLayout.VERTICAL);
        panel.addView(limitControls);
        renderLimits();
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
                .setMessage(activity.getString(R.string.reset_service_settings_message, service)
                        + (usage.isLimitProtectionEnabled()
                        ? " " + activity.getString(R.string.reset_limits_at_midnight) : ""))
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
        Switch scrolling = toggle(activity, R.string.limit_feed_scrolling, usage.getRequestedLimit(limit) != 0);
        limitControls.addView(scrolling);
        TextView status = pendingStatus();
        limitControls.addView(status);
        updateFeedLimitStatus(status);
        scrolling.setOnCheckedChangeListener((view, checked) -> {
            usage.setScreenLimitEnabled(checked);
            updateFeedLimitStatus(status);
        });
    }

    private void updateFeedLimitStatus(TextView status) {
        int state = usage.isScreenLimitEnabled() ? R.string.feed_limit_on : R.string.feed_limit_off;
        updatePendingStatus(status, UsageManager.Limit.FEED_LIMIT_ENABLED, activity.getString(state));
    }

    private void addLimitProtection() {
        boolean enabled = usage.isLimitProtectionEnabled();
        boolean pendingOff = usage.isProtectionOffPending();
        Switch protection = toggle(activity, R.string.limit_protection, enabled && !pendingOff);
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
                    .setTitle(pendingOff ? R.string.limit_protection_keep_title : R.string.limit_protection_title)
                    .setMessage(activity.getString(R.string.limit_protection_message) + " "
                            + activity.getString(pendingOff ? R.string.limit_protection_keep_message
                            : R.string.limit_protection_turn_off_message))
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(pendingOff ? R.string.limit_protection_keep : R.string.limit_protection_enable,
                            (dialog, which) -> {
                        usage.setLimitProtectionEnabled(true);
                        renderLimits();
                    })
                    .show();
        });
        limitControls.addView(protection);
        if (pendingOff) {
            limitControls.addView(label(activity, activity.getString(R.string.limit_protection_off_pending),
                    14, false, activity.getColor(R.color.secondary_text)));
        }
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

    private void addScreenLimit() {
        UsageManager.Limit limit = UsageManager.Limit.FEED_SCREENS;
        EditText input = new EditText(activity);
        input.setId(View.generateViewId());
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setSelectAllOnFocus(true);
        input.setTextColor(activity.getColor(R.color.primary_text));
        input.setText(Integer.toString(usage.getRequestedLimit(limit)));

        TextView title = label(activity, activity.getString(R.string.feed_screens_per_interval), 16, true,
                activity.getColor(R.color.primary_text));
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
        TextView status = pendingStatus();
        limitControls.addView(status);
        updatePendingStatus(status, limit, quantity(activity, R.plurals.screens, usage.getScreenLimit()));

        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {}

            @Override public void afterTextChanged(Editable text) {
                try {
                    int screens = Integer.parseInt(text.toString());
                    if (screens > 0) {
                        usage.setScreenLimit(screens);
                        updatePendingStatus(status, limit, quantity(activity, R.plurals.screens, usage.getScreenLimit()));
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
                input.setText(Integer.toString(usage.getRequestedLimit(limit)));
            }
        });
    }

    private void addResetInterval() {
        UsageManager.Limit limit = UsageManager.Limit.RESET_MINUTES;
        int requested = usage.getRequestedLimit(limit);
        String[] labels = new String[RESET_MINUTES.length];
        int selected = 0;
        for (int i = 0; i < RESET_MINUTES.length; i++) {
            labels[i] = intervalLabel(RESET_MINUTES[i]);
            if (RESET_MINUTES[i] == requested) selected = i;
        }
        TextView status = pendingStatus();
        addChoices(activity, limitControls, R.string.reset_scroll_limit_every, 16, labels, selected, index -> {
            if (RESET_MINUTES[index] != usage.getRequestedLimit(limit)) {
                usage.setResetMinutes(RESET_MINUTES[index]);
                updatePendingStatus(status, limit, intervalLabel(usage.getResetMinutes()));
            }
        });
        limitControls.addView(status);
        updatePendingStatus(status, limit, intervalLabel(usage.getResetMinutes()));
    }

    private String intervalLabel(int minutes) {
        return minutes % 60 == 0 ? quantity(activity, R.plurals.hours, minutes / 60)
                : quantity(activity, R.plurals.minutes, minutes);
    }

    private void addMinutesStepper() {
        UsageManager.Limit limit = UsageManager.Limit.DAILY_MINUTES;
        limitControls.addView(label(activity, activity.getString(R.string.minutes_per_day), 16, true,
                activity.getColor(R.color.primary_text)));
        LinearLayout row = new LinearLayout(activity);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        TextView valueText = label(activity, quantity(activity, R.plurals.minutes, usage.getRequestedLimit(limit)),
                17, true, activity.getColor(R.color.primary_text));
        Button less = button(activity, "−");
        Button more = button(activity, "+");
        row.addView(less);
        row.addView(valueText, new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(more);
        limitControls.addView(row);
        TextView status = pendingStatus();
        limitControls.addView(status);
        updatePendingStatus(status, limit, quantity(activity, R.plurals.minutes, usage.getDailyMinutes()));
        less.setOnClickListener(v -> adjustMinutes(-1, valueText, status));
        more.setOnClickListener(v -> adjustMinutes(1, valueText, status));
    }

    private void adjustMinutes(int amount, TextView valueText, TextView status) {
        UsageManager.Limit limit = UsageManager.Limit.DAILY_MINUTES;
        usage.adjustDailyMinutes(amount);
        valueText.setText(quantity(activity, R.plurals.minutes, usage.getRequestedLimit(limit)));
        updatePendingStatus(status, limit, quantity(activity, R.plurals.minutes, usage.getDailyMinutes()));
    }

    private TextView pendingStatus() {
        return label(activity, "", 14, false, activity.getColor(R.color.secondary_text));
    }

    private void updatePendingStatus(TextView status, UsageManager.Limit limit, String currentValue) {
        boolean pending = usage.getRequestedLimit(limit) != usage.getLimit(limit);
        status.setVisibility(pending ? View.VISIBLE : View.GONE);
        if (pending) status.setText(activity.getString(R.string.limit_change_pending, currentValue));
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
