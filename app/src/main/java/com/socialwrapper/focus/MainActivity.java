package com.socialwrapper.focus;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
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
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import android.webkit.WebView;

import java.util.Locale;

public final class MainActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private SocialPreferences preferences;
    private UsageManager usage;
    private SocialBrowser browser;
    private WebView webView;
    private LinearLayout root;
    private LinearLayout header;
    private TextView remaining;
    private ScrollView settingsPanel;
    private int headerScrollAnchor;
    private boolean settingsOpen;
    private boolean scrollNoticeVisible;

    private final Runnable hideScrollNotice = () -> {
        scrollNoticeVisible = false;
        updateCounters();
    };

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        preferences = new SocialPreferences(this);
        usage = new UsageManager(this, new UsageManager.Listener() {
            @Override public void onUsageChanged() { updateCounters(); }
            @Override public void onTimeLimitReached() {
                showTimeLock();
                Toast.makeText(MainActivity.this, "Daily browsing limit reached", Toast.LENGTH_LONG).show();
            }
        });
        usage.initialize(getIntent().getBooleanExtra("resetDailyUsage", false));
        buildInterface();
        browser = new SocialBrowser(this, webView, preferences, (delta, viewport) -> {
            boolean blocked = usage.recordScroll(delta, viewport);
            if (blocked && usage.isScreensLocked()) handler.post(this::showScrollLimitNotice);
            return blocked;
        });
        setContentView(root);
        if (usage.isTimeLocked()) showTimeLock(); else browser.loadSite(0);
        updateCounters();
    }

    private void buildInterface() {
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.rgb(16, 17, 26));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            root.setOnApplyWindowInsetsListener((view, windowInsets) -> {
                int types = WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout();
                if (settingsOpen) types |= WindowInsets.Type.ime();
                Insets insets = windowInsets.getInsets(types);
                view.setPadding(insets.left, insets.top, insets.right, insets.bottom);
                return new WindowInsets.Builder(windowInsets)
                        .setInsets(types, Insets.NONE)
                        .build();
            });
        }

        header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(12), dp(6), dp(12), dp(6));
        Button menuButton = button("☰");
        menuButton.setContentDescription("Open menu");
        menuButton.setPadding(0, 0, 0, 0);
        header.addView(menuButton, new LinearLayout.LayoutParams(dp(48), dp(44)));
        menuButton.setOnClickListener(v -> showMenu(menuButton));
        remaining = label("", 13, true, Color.rgb(204, 201, 255));
        remaining.setSingleLine(true);
        remaining.setEllipsize(android.text.TextUtils.TruncateAt.END);
        remaining.setPadding(dp(12), dp(8), 0, dp(8));
        header.addView(remaining, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(header);

        webView = new WebView(this);
        webView.setOnScrollChangeListener((view, x, y, oldX, oldY) -> {
            if (y != oldY) updateHeaderOnScroll(y);
        });
        root.addView(webView, new LinearLayout.LayoutParams(-1, 0, 1));
    }

    private void updateHeaderOnScroll(int y) {
        int threshold = dp(16);
        if (y <= 0 || settingsOpen || scrollNoticeVisible || usage.isTimeLocked()) {
            showHeader();
        } else if (header.getVisibility() == View.VISIBLE) {
            headerScrollAnchor = Math.min(headerScrollAnchor, y);
            if (y - headerScrollAnchor >= threshold) {
                header.setVisibility(View.GONE);
                headerScrollAnchor = y;
            }
        } else if (!webView.canScrollVertically(1)) {
            // Expanding the WebView can move its scroll position back to the end of the page.
            headerScrollAnchor = y;
        } else {
            headerScrollAnchor = Math.max(headerScrollAnchor, y);
            if (headerScrollAnchor - y >= threshold) showHeader();
        }
    }

    private void showHeader() {
        header.setVisibility(View.VISIBLE);
        headerScrollAnchor = Math.max(0, webView.getScrollY());
    }

    private void showMenu(View anchor) {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(0, dp(6), 0, dp(6));
        content.setBackground(new ColorDrawable(Color.rgb(31, 32, 46)));

        PopupWindow menu = new PopupWindow(content, dp(232), ViewGroup.LayoutParams.WRAP_CONTENT, true);
        menu.setBackgroundDrawable(new ColorDrawable(Color.rgb(31, 32, 46)));
        menu.setOutsideTouchable(true);
        menu.setElevation(dp(8));

        for (int i = 0; i < SocialPreferences.SITES.length; i++) {
            final int site = i;
            addMenuItem(content, menu, i, SocialPreferences.SITES[i],
                    preferences.getSelectedSite() == i, () -> selectSite(site));
        }
        View divider = new View(this);
        divider.setBackgroundColor(Color.rgb(66, 67, 82));
        LinearLayout.LayoutParams dividerParams = new LinearLayout.LayoutParams(-1, dp(1));
        dividerParams.setMargins(dp(14), dp(4), dp(14), dp(4));
        content.addView(divider, dividerParams);
        addMenuItem(content, menu, 3, "Settings", false, this::openSettings);
        menu.showAsDropDown(anchor, -dp(4), dp(2), Gravity.START);
    }

    private void addMenuItem(LinearLayout menuContent, PopupWindow menu, int iconKind,
                             String title, boolean selected, Runnable action) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), 0, dp(16), 0);
        row.setBackgroundResource(android.R.drawable.list_selector_background);
        row.setClickable(true);
        row.setFocusable(true);

        ImageView icon = new ImageView(this);
        icon.setImageDrawable(new MenuIconDrawable(iconKind));
        row.addView(icon, new LinearLayout.LayoutParams(dp(24), dp(24)));

        TextView text = label(title, 15, selected, Color.WHITE);
        text.setPadding(dp(16), 0, 0, 0);
        row.addView(text, new LinearLayout.LayoutParams(0, -2, 1));
        if (selected) {
            TextView check = label("✓", 16, true, Color.rgb(204, 201, 255));
            check.setPadding(0, 0, 0, 0);
            row.addView(check);
        }
        row.setOnClickListener(v -> {
            menu.dismiss();
            action.run();
        });
        menuContent.addView(row, new LinearLayout.LayoutParams(-1, dp(48)));
    }

    private void selectSite(int site) {
        if (usage.isScreensLocked()) {
            showScrollLimitNotice();
            return;
        }
        preferences.setSelectedSite(site);
        loadSite(site);
    }

    private void loadSite(int site) {
        boolean wasSettingsOpen = settingsOpen;
        closeSettings(false);
        showHeader();
        webView.setVisibility(View.VISIBLE);
        if (usage.isTimeLocked()) {
            showTimeLock();
            return;
        }
        if (wasSettingsOpen) usage.resumeAfterSettings();
        browser.loadSite(site);
    }

    private void openSettings() {
        settingsOpen = true;
        showHeader();
        webView.setVisibility(View.GONE);
        usage.pauseForSettings();
        settingsPanel = SettingsPanel.create(this, preferences, usage, new SettingsPanel.Listener() {
            @Override public void onFilterChanged() { browser.injectFilters(); }
            @Override public void onClose() { closeSettings(true); }
        });
        root.addView(settingsPanel, new LinearLayout.LayoutParams(-1, 0, 1));
        root.requestApplyInsets();
    }

    private void closeSettings(boolean resumeTimer) {
        if (!settingsOpen) return;
        settingsOpen = false;
        if (settingsPanel != null) {
            getSystemService(InputMethodManager.class)
                    .hideSoftInputFromWindow(settingsPanel.getWindowToken(), 0);
            root.removeView(settingsPanel);
        }
        settingsPanel = null;
        root.requestApplyInsets();
        if (webView != null) webView.setVisibility(View.VISIBLE);
        if (resumeTimer && !usage.isTimeLocked()) usage.resumeAfterSettings();
        else if (resumeTimer && usage.isTimeLocked()) showTimeLock();
        if (browser != null) browser.injectFilters();
    }

    private void showTimeLock() {
        showHeader();
        webView.loadDataWithBaseURL(null, lockHtml("Daily browsing time reached"), "text/html", "UTF-8", null);
    }

    private void showScrollLimitNotice() {
        if (!usage.isScreensLocked()) return;
        scrollNoticeVisible = true;
        showHeader();
        updateCounters();
        handler.removeCallbacks(hideScrollNotice);
        handler.postDelayed(hideScrollNotice, 3500);
    }

    private String lockHtml(String title) {
        return "<html><meta name='viewport' content='width=device-width,initial-scale=1'><body style='margin:0;background:#10111a;color:white;font:16px sans-serif;display:grid;place-items:center;height:100vh;text-align:center'><main><h1>"
                + title + "</h1><p>Your limit resets at local midnight.</p></main></body></html>";
    }

    private void updateCounters() {
        if (remaining == null || usage == null) return;
        if (scrollNoticeVisible && !usage.isScreensLocked()) {
            scrollNoticeVisible = false;
            handler.removeCallbacks(hideScrollNotice);
        }
        long elapsed = usage.getElapsedForegroundMillis();
        long left = usage.getTimeLeft(elapsed);
        long screensLeft = usage.getScreensLeft();
        String timeLeft = String.format(Locale.getDefault(), "%02d:%02d left",
                left / 60_000, (left / 1000) % 60);
        String status = scrollNoticeVisible
                ? String.format(Locale.getDefault(), "%02d:%02d · %d screens · LIMIT REACHED",
                        left / 60_000, (left / 1000) % 60, screensLeft)
                : usage.isScreenLimitEnabled()
                        ? String.format(Locale.getDefault(), "%s · %d screens left", timeLeft, screensLeft)
                        : timeLeft + " · screen limit off";
        remaining.setText(status);
        remaining.setTextColor(scrollNoticeVisible ? Color.rgb(255, 190, 96) : Color.rgb(204, 201, 255));
    }

    @Override protected void onResume() {
        super.onResume();
        if (usage == null) return;
        usage.onResume(!settingsOpen);
        if (usage.isTimeLocked()) showTimeLock();
    }

    @Override protected void onPause() {
        if (usage != null) usage.onPause();
        super.onPause();
    }

    @Override public void onBackPressed() {
        if (settingsOpen) closeSettings(true);
        else if (browser != null && browser.canGoBack()) {
            showHeader();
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
