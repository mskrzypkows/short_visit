package com.socialwrapper.focus;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.TextView;
import android.widget.Toast;
import android.webkit.WebView;

import java.util.Locale;

abstract class SocialFocusActivity extends Activity implements SocialBrowser.PageListener {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private SocialPreferences preferences;
    private Locale appLocale;
    private ReleaseUpdates releaseUpdates;
    private UsageManager usage;
    private SocialBrowser browser;
    private WebView webView;
    private LinearLayout root;
    private SystemBars systemBars;
    private SocialSite pageSite;
    private boolean bottomComposerPinned;
    private CollapsingHeader collapsingHeader;
    private TextView remaining;
    private TextView compactRemaining;
    private SettingsPanel settingsPanel;
    private int pageBackground;
    private int chromeBackground;
    private boolean settingsOpen;
    private AlertDialog advancedSettings;
    private boolean resumed;
    private boolean showingTimeLock;
    private boolean scrollNoticeVisible;
    private final Runnable hideScrollNotice = () -> {
        scrollNoticeVisible = false;
        updateCounters();
    };

    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        preferences = new SocialPreferences(base);
        appLocale = resolveAppLocale();
        Configuration override = new Configuration();
        override.setLocale(appLocale);
        SocialPreferences.ColorScheme scheme = preferences.getColorScheme();
        if (scheme != SocialPreferences.ColorScheme.SYSTEM) {
            override.uiMode = scheme == SocialPreferences.ColorScheme.DARK
                    ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO;
        }
        applyOverrideConfiguration(override);
    }

    @SuppressWarnings("deprecation") // Configuration.locale is required on Android 6.
    private Locale resolveAppLocale() {
        Configuration system = Resources.getSystem().getConfiguration();
        Locale systemLocale = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N
                ? system.getLocales().get(0) : system.locale;
        return preferences.getAppLanguage().resolve(systemLocale);
    }

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        releaseUpdates = new ReleaseUpdates(this);
        pageBackground = chromeBackground = getColor(R.color.surface);
        usage = new UsageManager(new UsageManager.Listener() {
            @Override public void onUsageChanged() { updateCounters(); }
            @Override public void onTimeLimitReached() {
                showTimeLock();
                Toast.makeText(SocialFocusActivity.this, R.string.daily_browsing_limit_reached,
                        Toast.LENGTH_LONG).show();
            }
        });
        if (saved == null && getIntent().getBooleanExtra("resetDailyUsage", false)) {
            for (SocialSite site : SocialSite.values()) {
                preferences.forSite(site).edit().remove("date").remove("used")
                        .remove("screens").remove("windowStart").apply();
            }
        }
        usage.selectSite(preferences);
        buildInterface();
        setContentView(root);
        Bundle history = saved == null ? null : saved.getBundle("browserHistory");
        if (usage.isTimeLocked()) showTimeLock();
        else if (history == null || webView.restoreState(history) == null) {
            browser.loadSite(preferences.getSelectedSite());
        }
        if (saved != null && saved.getBoolean("settingsOpen")) {
            openSettings();
            if (saved.getBoolean("advancedSettingsOpen")) openAdvancedSettings();
        }
        updateCounters();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putBoolean("settingsOpen", settingsOpen);
        out.putBoolean("advancedSettingsOpen", advancedSettings != null && advancedSettings.isShowing());
        if (!showingTimeLock) {
            Bundle history = new Bundle();
            if (webView.saveState(history) != null) out.putBundle("browserHistory", history);
        }
    }

    private void buildInterface() {
        root = new LinearLayout(this) {
            @Override protected void dispatchDraw(Canvas canvas) {
                super.dispatchDraw(canvas);
                systemBars.draw(canvas, getWidth(), getHeight());
            }
        };
        systemBars = new SystemBars(getWindow(), root, getColor(R.color.surface));
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(chromeBackground);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            root.setOnApplyWindowInsetsListener((view, windowInsets) -> applyFeedInsets(windowInsets));
        }

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(12), dp(6), dp(12), dp(6));
        Button menuButton = button("☰");
        menuButton.setContentDescription(getString(R.string.open_menu));
        menuButton.setPadding(0, 0, 0, 0);
        header.addView(menuButton, new LinearLayout.LayoutParams(dp(48), dp(44)));
        menuButton.setOnClickListener(v -> showMenu(menuButton));
        remaining = label("", 13, true, Color.rgb(204, 201, 255));
        remaining.setSingleLine(true);
        remaining.setEllipsize(android.text.TextUtils.TruncateAt.END);
        remaining.setPadding(dp(12), dp(8), 0, dp(8));
        header.addView(remaining, new LinearLayout.LayoutParams(0, -2, 1));
        webView = new WebView(this);
        webView.setBackgroundColor(getColor(R.color.surface));
        webView.setOverScrollMode(View.OVER_SCROLL_NEVER);
        compactRemaining = label("", 12, true, getColor(R.color.primary_text));
        compactRemaining.setSingleLine(true);
        compactRemaining.setEllipsize(android.text.TextUtils.TruncateAt.END);
        compactRemaining.setPadding(dp(9), dp(3), dp(9), dp(3));
        GradientDrawable badge = new GradientDrawable();
        badge.setColor(getColor(R.color.badge));
        badge.setCornerRadius(dp(12));
        compactRemaining.setBackground(badge);
        browser = new SocialBrowser(this, webView, preferences,
                usage::recordScroll, () -> handler.post(this::showScrollLimitNotice), this);
        collapsingHeader = new CollapsingHeader(root, header, compactRemaining, webView, browser, usage, systemBars);
    }

    @Override public void onPageBackgroundChanged(int color) {
        pageBackground = color;
        updateChromeBackground();
    }

    @Override public void onBottomComposerChanged(boolean pinned) {
        if (bottomComposerPinned == pinned) return;
        bottomComposerPinned = pinned;
        root.requestApplyInsets();
    }

    @Override public void onPageSiteChanged(SocialSite site) {
        if (site != null && preferences.getSelectedSite() != site) {
            activateSite(site);
            if (settingsOpen) {
                closeSettings(false);
                openSettings();
            }
            if (usage.isTimeLocked()) showTimeLock();
        }
        if (pageSite == site) return;
        pageSite = site;
        updateSystemBars();
    }

    private void updateChromeBackground() {
        int surface = getColor(R.color.surface);
        boolean matchPage = !settingsOpen && !usage.isTimeLocked()
                && isLightBackground(pageBackground) == isLightBackground(surface);
        int color = matchPage ? pageBackground : surface;
        if (chromeBackground == color) return;
        chromeBackground = color;
        root.setBackgroundColor(color);
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            getWindow().setBackgroundDrawable(new ColorDrawable(color));
        }
        systemBars.updateAppearance(isLightBackground(chromeBackground));
        updateCounters();
    }

    private static boolean isLightBackground(int color) {
        return 299 * Color.red(color) + 587 * Color.green(color)
                + 114 * Color.blue(color) >= 128_000;
    }

    private WindowInsets applyFeedInsets(WindowInsets windowInsets) {
        boolean edgeToEdgeFeed = !settingsOpen && !usage.isTimeLocked() && !isInMultiWindowMode();
        // LinkedIn anchors its bottom controls to the WebView's edge when they reappear.
        boolean padFeedBottom = pageSite == SocialSite.LINKEDIN;
        SystemBars.Layout layout = systemBars.layout(windowInsets, edgeToEdgeFeed, settingsOpen, padFeedBottom,
                bottomComposerPinned);
        Insets padding = layout.padding();
        root.setPadding(padding.left, padding.top, padding.right, padding.bottom);
        collapsingHeader.setTopInset(layout.feedTopInset());
        return layout.remainingInsets();
    }

    private void updateSystemBars() {
        if (systemBars == null) return;
        int statusBackground = settingsOpen || usage.isTimeLocked() || pageSite == null
                ? Color.TRANSPARENT : pageSite.statusBarBackground;
        systemBars.update(statusBackground, isLightBackground(chromeBackground));
    }

    private void showMenu(View anchor) {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(0, dp(6), 0, dp(6));
        content.setBackground(new ColorDrawable(getColor(R.color.menu_surface)));

        PopupWindow menu = new PopupWindow(content, dp(232), ViewGroup.LayoutParams.WRAP_CONTENT, true);
        menu.setBackgroundDrawable(new ColorDrawable(getColor(R.color.menu_surface)));
        menu.setOutsideTouchable(true);
        menu.setElevation(dp(8));

        for (SocialSite site : SocialSite.values()) {
            addMenuItem(content, menu, site.id, site.displayName,
                    preferences.getSelectedSite() == site, () -> selectSite(site));
        }
        View divider = new View(this);
        divider.setBackgroundColor(getColor(R.color.divider));
        LinearLayout.LayoutParams dividerParams = new LinearLayout.LayoutParams(-1, dp(1));
        dividerParams.setMargins(dp(14), dp(4), dp(14), dp(4));
        content.addView(divider, dividerParams);
        addMenuItem(content, menu, MenuIconDrawable.SETTINGS, getString(R.string.settings), false, this::openSettings);
        if (!settingsOpen && !usage.isTimeLocked() && preferences.isSnapshotCaptureEnabled()) {
            addMenuItem(content, menu, MenuIconDrawable.SETTINGS, getString(R.string.snapshot_capture),
                    false, () -> capture(webView));
        }
        menu.showAsDropDown(anchor, -dp(4), dp(2), Gravity.START);
    }

    WebView browsingPage() {
        return settingsOpen || usage.isTimeLocked() ? null : webView;
    }

    abstract void capture(WebView page);

    final void addMenuItem(LinearLayout menuContent, PopupWindow menu, int iconKind,
                           String title, boolean selected, Runnable action) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), 0, dp(16), 0);
        row.setBackgroundResource(android.R.drawable.list_selector_background);
        row.setClickable(true);
        row.setFocusable(true);

        ImageView icon = new ImageView(this);
        icon.setImageDrawable(new MenuIconDrawable(iconKind, getColor(R.color.menu_icon)));
        row.addView(icon, new LinearLayout.LayoutParams(dp(24), dp(24)));

        TextView text = label(title, 15, selected, getColor(R.color.primary_text));
        text.setPadding(dp(16), 0, 0, 0);
        row.addView(text, new LinearLayout.LayoutParams(0, -2, 1));
        row.setOnClickListener(v -> {
            menu.dismiss();
            action.run();
        });
        menuContent.addView(row, new LinearLayout.LayoutParams(-1, dp(48)));
    }

    private void selectSite(SocialSite site) {
        if (site == preferences.getSelectedSite() && usage.isScreensLocked() && !usage.isTimeLocked()) {
            closeSettings(true);
            showScrollLimitNotice();
            return;
        }
        closeSettings(false);
        activateSite(site);
        collapsingHeader.show();
        if (usage.isTimeLocked()) showTimeLock();
        else browser.loadSite(site);
    }

    private void activateSite(SocialSite site) {
        showingTimeLock = false;
        scrollNoticeVisible = false;
        preferences.setSelectedSite(site);
        usage.selectSite(preferences);
        if (resumed) usage.onResume(!settingsOpen);
        updateChromeBackground();
        updateSystemBars();
    }

    private void openSettings() {
        if (settingsOpen) return;
        settingsOpen = true;
        updateChromeBackground();
        collapsingHeader.show();
        collapsingHeader.setFeedVisible(false);
        usage.onPause();
        if (resumed) usage.onResume(false);
        updateCounters();
        settingsPanel = new SettingsPanel(this, preferences, usage, new SettingsPanel.Listener() {
            @Override public void onAdvancedSettings() { openAdvancedSettings(); }
            @Override public void onCheckForUpdates() { releaseUpdates.checkNow(); }
            @Override public void onFilterChanged() { browser.injectFilters(); }
            @Override public void onResetSettings() {
                preferences.resetFilters();
                usage.resetLimits();
                closeSettings(false);
                openSettings();
                int message = usage.isLimitProtectionEnabled()
                        ? R.string.settings_reset_limits_pending : R.string.default_settings_restored;
                Toast.makeText(SocialFocusActivity.this, message, Toast.LENGTH_SHORT).show();
            }
            @Override public void onClose() { closeSettings(true); }
        });
        root.addView(settingsPanel, new LinearLayout.LayoutParams(-1, 0, 1));
        updateSystemBars();
    }

    private void openAdvancedSettings() {
        advancedSettings = SettingsPanel.showAdvanced(this, preferences);
        advancedSettings.setOnDismissListener(dialog -> advancedSettings = null);
    }

    @Override protected void onDestroy() {
        if (advancedSettings != null) advancedSettings.dismiss();
        releaseUpdates.dismissPrompt();
        super.onDestroy();
    }

    private void closeSettings(boolean resumeTimer) {
        if (!settingsOpen) return;
        settingsOpen = false;
        updateChromeBackground();
        if (settingsPanel != null) {
            getSystemService(InputMethodManager.class)
                    .hideSoftInputFromWindow(settingsPanel.getWindowToken(), 0);
            root.removeView(settingsPanel);
        }
        settingsPanel = null;
        collapsingHeader.setFeedVisible(true);
        if (resumeTimer) {
            if (resumed) usage.onResume(true);
            if (usage.isTimeLocked()) showTimeLock();
        }
        if (browser != null) browser.injectFilters();
        updateSystemBars();
    }

    private void showTimeLock() {
        if (showingTimeLock) return;
        showingTimeLock = true;
        updateChromeBackground();
        collapsingHeader.show();
        updateSystemBars();
        webView.loadDataWithBaseURL(null, lockHtml(), "text/html", "UTF-8", null);
    }

    private void showScrollLimitNotice() {
        if (!usage.isScreensLocked() || scrollNoticeVisible) return;
        scrollNoticeVisible = true;
        if (!collapsingHeader.isVisible()) {
            Toast.makeText(this, R.string.feed_scroll_limit_reached, Toast.LENGTH_SHORT).show();
        }
        updateCounters();
        handler.removeCallbacks(hideScrollNotice);
        handler.postDelayed(hideScrollNotice, 3500);
    }

    private String lockHtml() {
        return "<html lang='" + appLocale.getLanguage()
                + "'><meta name='color-scheme' content='light dark'><meta name='viewport' content='width=device-width,initial-scale=1'><body style='margin:0;background:" + cssColor(R.color.surface)
                + ";color:" + cssColor(R.color.primary_text) + ";font:16px sans-serif;display:grid;place-items:center;height:100vh;text-align:center'><main><h1>"
                + getString(R.string.daily_browsing_time_reached) + "</h1><p>"
                + getString(R.string.time_lock_reset_info) + "</p></main></body></html>";
    }

    private String cssColor(int colorResource) {
        return String.format(Locale.ROOT, "#%06x", getColor(colorResource) & 0xFFFFFF);
    }

    private void updateCounters() {
        if (remaining == null || usage == null) return;
        if (settingsPanel != null) settingsPanel.refreshLimitsIfDayChanged();
        if (showingTimeLock && !settingsOpen && !usage.isTimeLocked()) {
            showingTimeLock = false;
            updateChromeBackground();
            updateSystemBars();
            browser.loadSite(preferences.getSelectedSite());
        }
        boolean screensLocked = usage.isScreensLocked();
        if (browser != null) browser.setScrollLocked(screensLocked);
        if (scrollNoticeVisible && !screensLocked) {
            scrollNoticeVisible = false;
            handler.removeCallbacks(hideScrollNotice);
        }
        long elapsed = usage.getElapsedForegroundMillis();
        long left = usage.getTimeLeft(elapsed);
        int screensLeft = (int) usage.getScreensLeft();
        String time = String.format(appLocale, "%02d:%02d", left / 60_000, (left / 1000) % 60);
        String screenCount = getResources().getQuantityString(R.plurals.screens, screensLeft, screensLeft);
        String counters = usage.isScreenLimitEnabled()
                ? getString(R.string.time_and_screens_left, time, screenCount)
                : getString(R.string.time_left_no_screen_limit, time);
        String status = scrollNoticeVisible
                ? getString(R.string.screen_limit_notice, time, screenCount)
                : counters;
        if (!status.contentEquals(remaining.getText())) remaining.setText(status);
        if (!counters.contentEquals(compactRemaining.getText())) compactRemaining.setText(counters);
        boolean darkText = isLightBackground(chromeBackground);
        int color = scrollNoticeVisible
                ? (darkText ? 0xFF874105 : 0xFFFFBE60)
                : (darkText ? 0xFF26233F : 0xFFCCC9FF);
        if (remaining.getCurrentTextColor() != color) remaining.setTextColor(color);
        int badgeColor = getColor(scrollNoticeVisible ? R.color.notice : R.color.primary_text);
        if (compactRemaining.getCurrentTextColor() != badgeColor) compactRemaining.setTextColor(badgeColor);
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) updateSystemBars();
    }

    @Override public void onMultiWindowModeChanged(boolean inMultiWindowMode, Configuration configuration) {
        super.onMultiWindowModeChanged(inMultiWindowMode, configuration);
        updateSystemBars();
    }

    @Override protected void onResume() {
        super.onResume();
        if (!appLocale.equals(resolveAppLocale())) {
            recreate();
            return;
        }
        resumed = true;
        if (usage == null) return;
        usage.onResume(!settingsOpen);
        if (usage.isTimeLocked()) showTimeLock();
        else updateSystemBars();
        releaseUpdates.onResume();
    }

    @Override protected void onPause() {
        resumed = false;
        releaseUpdates.onPause();
        collapsingHeader.onPause();
        if (usage != null) usage.onPause();
        super.onPause();
    }

    @Override public void onBackPressed() {
        if (settingsOpen) closeSettings(true);
        else if (!usage.isTimeLocked() && browser != null && browser.canGoBack()) {
            collapsingHeader.show();
            browser.goBack();
        }
        else super.onBackPressed();
    }

    private TextView label(String text, int size, boolean bold, int color) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        view.setPadding(0, dp(8), dp(8), dp(8));
        return view;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private Button button(String text) {
        Button view = new Button(this);
        view.setText(text);
        view.setAllCaps(false);
        view.setTextColor(Color.WHITE);
        view.setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.rgb(99, 91, 255)));
        return view;
    }

}
