package com.socialwrapper.focus;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.res.Configuration;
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
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.animation.PathInterpolator;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import android.webkit.WebView;

import java.util.Locale;

abstract class SocialFocusActivity extends Activity implements SocialBrowser.PageListener {
    private static final long HEADER_TRANSITION_MS = 200;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private SocialPreferences preferences;
    private UsageManager usage;
    private SocialBrowser browser;
    private WebView webView;
    private LinearLayout root;
    private SystemBars systemBars;
    private SocialSite pageSite;
    private LinearLayout header;
    private FrameLayout headerSlot;
    private FrameLayout feed;
    private TextView remaining;
    private TextView compactRemaining;
    private ScrollView settingsPanel;
    private int pageBackground;
    private int chromeBackground;
    private int feedTopInset;
    private int navigationScrollAnchor;
    private boolean navigationDirectionTracked;
    private int headerScrollAnchor;
    private int headerSwipeDirection;
    private float feedTouchStartX;
    private float feedTouchStartY;
    private boolean headerVisible = true;
    private float headerReveal = 1f;
    private ValueAnimator headerAnimator;
    private boolean settingsOpen;
    private AlertDialog advancedSettings;
    private boolean resumed;
    private boolean showingTimeLock;
    private boolean scrollNoticeVisible;
    private boolean trackingHeaderScroll;
    private boolean touchingFeed;
    private boolean viewportScrolled;

    private final Runnable settleHeader = this::updateHeaderVisibility;
    private final Runnable hideScrollNotice = () -> {
        scrollNoticeVisible = false;
        updateCounters();
    };

    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        preferences = new SocialPreferences(base);
        SocialPreferences.ColorScheme scheme = preferences.getColorScheme();
        if (scheme != SocialPreferences.ColorScheme.SYSTEM) {
            Configuration override = new Configuration();
            override.uiMode = scheme == SocialPreferences.ColorScheme.DARK
                    ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO;
            applyOverrideConfiguration(override);
        }
    }

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        pageBackground = chromeBackground = getColor(R.color.surface);
        usage = new UsageManager(new UsageManager.Listener() {
            @Override public void onUsageChanged() { updateCounters(); }
            @Override public void onTimeLimitReached() {
                showTimeLock();
                Toast.makeText(SocialFocusActivity.this, "Daily browsing limit reached", Toast.LENGTH_LONG).show();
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
        browser = new SocialBrowser(this, webView, preferences,
                usage::recordScroll, () -> handler.post(this::showScrollLimitNotice), this);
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
        headerSlot = new FrameLayout(this);
        headerSlot.addView(header, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        root.addView(headerSlot, new LinearLayout.LayoutParams(-1, -2));

        webView = new WebView(this);
        webView.setBackgroundColor(getColor(R.color.surface));
        webView.setOverScrollMode(View.OVER_SCROLL_NEVER);
        webView.setOnGenericMotionListener((view, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_SCROLL) {
                if (!trackingHeaderScroll) beginHeaderTracking();
                scheduleHeaderUpdate();
            }
            return false;
        });
        webView.setOnScrollChangeListener((view, x, y, oldX, oldY) -> {
            if (y == oldY || !trackingHeaderScroll) return;
            viewportScrolled = true;
            updateNavigationBackdropForScroll(y);
            headerScrollAnchor = headerVisible
                    ? Math.min(headerScrollAnchor, y) : Math.max(headerScrollAnchor, y);
            scheduleHeaderUpdate();
        });
        feed = new FrameLayout(this) {
            @Override public boolean dispatchTouchEvent(MotionEvent event) {
                trackFeedTouch(event);
                return super.dispatchTouchEvent(event);
            }
        };
        feed.addView(webView, new FrameLayout.LayoutParams(-1, -1, Gravity.BOTTOM));

        compactRemaining = label("", 12, true, getColor(R.color.primary_text));
        compactRemaining.setSingleLine(true);
        compactRemaining.setEllipsize(android.text.TextUtils.TruncateAt.END);
        compactRemaining.setPadding(dp(9), dp(3), dp(9), dp(3));
        GradientDrawable badge = new GradientDrawable();
        badge.setColor(getColor(R.color.badge));
        badge.setCornerRadius(dp(12));
        compactRemaining.setBackground(badge);
        compactRemaining.setVisibility(View.GONE);
        FrameLayout.LayoutParams badgeParams = new FrameLayout.LayoutParams(
                -2, -2, Gravity.TOP | Gravity.END);
        badgeParams.setMargins(dp(10), dp(6), dp(10), 0);
        feed.addView(compactRemaining, badgeParams);
        root.addView(feed, new LinearLayout.LayoutParams(-1, 0, 1));
    }

    @Override public void onPageBackgroundChanged(int color) {
        pageBackground = color;
        updateChromeBackground();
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
        SystemBars.Layout layout = systemBars.layout(windowInsets, edgeToEdgeFeed, settingsOpen);
        Insets padding = layout.padding();
        root.setPadding(padding.left, padding.top, padding.right, padding.bottom);
        updateFeedTopInset(layout.feedTopInset());
        return layout.remainingInsets();
    }

    private void updateFeedTopInset(int inset) {
        if (feedTopInset == inset) return;
        feedTopInset = inset;
        headerSlot.setPadding(0, inset, 0, 0);
        FrameLayout.LayoutParams badgeParams = (FrameLayout.LayoutParams) compactRemaining.getLayoutParams();
        badgeParams.topMargin = inset + dp(6);
        compactRemaining.setLayoutParams(badgeParams);
        if (browser != null && (!headerVisible || headerAnimator != null)) {
            browser.setTopStatusInset(inset);
        }
    }

    private void updateSystemBars() {
        if (systemBars == null) return;
        int statusBackground = settingsOpen || usage.isTimeLocked() || pageSite == null
                ? Color.TRANSPARENT : pageSite.statusBarBackground;
        systemBars.update(statusBackground, isLightBackground(chromeBackground));
    }

    private void scheduleHeaderUpdate() {
        if (!trackingHeaderScroll || touchingFeed) return;
        handler.removeCallbacks(settleHeader);
        handler.postDelayed(settleHeader, 120);
    }

    private void beginHeaderTracking() {
        trackingHeaderScroll = true;
        headerScrollAnchor = webView.getScrollY();
        navigationScrollAnchor = headerScrollAnchor;
        navigationDirectionTracked = false;
        viewportScrolled = false;
        headerSwipeDirection = 0;
    }

    private void trackFeedTouch(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (headerAnimator != null) headerAnimator.pause();
                touchingFeed = true;
                feedTouchStartX = event.getX();
                feedTouchStartY = event.getY();
                beginHeaderTracking();
                handler.removeCallbacks(settleHeader);
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
                trackingHeaderScroll = false;
                break;
            case MotionEvent.ACTION_UP:
                float dx = event.getX() - feedTouchStartX;
                float dy = feedTouchStartY - event.getY();
                if (trackingHeaderScroll && Math.abs(dy) >= dp(32) && Math.abs(dy) > Math.abs(dx)) {
                    headerSwipeDirection = dy > 0 ? 1 : -1;
                }
                touchingFeed = false;
                scheduleHeaderUpdate();
                if (!trackingHeaderScroll) resumeHeaderAnimation();
                break;
            case MotionEvent.ACTION_CANCEL:
                touchingFeed = false;
                scheduleHeaderUpdate();
                if (!trackingHeaderScroll) resumeHeaderAnimation();
                break;
        }
    }

    private void updateHeaderVisibility() {
        trackingHeaderScroll = false;
        if (settingsOpen || usage.isTimeLocked()) return;
        int y = webView.getScrollY();
        int delta = y - headerScrollAnchor;
        int threshold = dp(16);
        // A scrollable element inside the page can move without changing WebView's scroll position.
        int direction = Math.abs(delta) >= threshold ? Integer.signum(delta) : headerSwipeDirection;
        if (!navigationDirectionTracked && direction != 0) {
            updateNavigationBackdropDirection(direction);
        }
        if (!headerVisible && (direction < 0 || (viewportScrolled && y <= 0))) {
            setHeaderVisible(true, true);
        } else if (headerVisible && direction > 0 && !usage.isScreensLocked()) {
            setHeaderVisible(false, true);
        } else {
            resumeHeaderAnimation();
        }
    }

    private void showHeader() {
        handler.removeCallbacks(settleHeader);
        trackingHeaderScroll = false;
        setHeaderVisible(true, false);
        systemBars.fadeNavigationBackdrop(true, false);
    }

    private void setHeaderVisible(boolean visible, boolean animate) {
        if (headerVisible == visible && animate) return;
        if (headerAnimator != null) {
            ValueAnimator previous = headerAnimator;
            headerAnimator = null;
            previous.cancel();
        }
        headerVisible = visible;
        float targetReveal = visible ? 1f : 0f;
        int width = root.getWidth() - root.getPaddingLeft() - root.getPaddingRight();
        int fullFeedHeight = feed.getHeight()
                + (headerSlot.getVisibility() == View.VISIBLE ? headerSlot.getHeight() : 0);
        if (!animate || width <= 0 || fullFeedHeight <= 0 || headerReveal == targetReveal) {
            finishHeaderAnimation();
            return;
        }

        browser.setTopStatusInset(feedTopInset);
        header.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int toolbarHeight = header.getMeasuredHeight();
        int expandedHeight = toolbarHeight + feedTopInset;
        setViewHeight(header, toolbarHeight);
        // Keep Chromium's viewport fixed and bottom-aligned while the parent clips its top edge.
        setViewHeight(webView, fullFeedHeight);
        drawHeaderFrame(headerReveal, expandedHeight);
        headerSlot.setVisibility(View.VISIBLE);
        compactRemaining.setVisibility(View.VISIBLE);

        headerAnimator = ValueAnimator.ofFloat(headerReveal, targetReveal);
        headerAnimator.setDuration(HEADER_TRANSITION_MS);
        headerAnimator.setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f));
        headerAnimator.addUpdateListener(animation ->
                drawHeaderFrame((float) animation.getAnimatedValue(), expandedHeight));
        headerAnimator.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                if (headerAnimator != animation) return;
                headerAnimator = null;
                finishHeaderAnimation();
            }
        });
        headerAnimator.start();
    }

    private void drawHeaderFrame(float reveal, int expandedHeight) {
        headerReveal = reveal;
        // Move only the feed's top edge; the weighted viewport still ends at the same bottom edge.
        setViewHeight(headerSlot, Math.round(expandedHeight * reveal));
        header.setAlpha(reveal);
        compactRemaining.setAlpha(1f - reveal);
    }

    private void finishHeaderAnimation() {
        headerReveal = headerVisible ? 1f : 0f;
        headerSlot.setVisibility(headerVisible ? View.VISIBLE : View.GONE);
        setViewHeight(headerSlot, ViewGroup.LayoutParams.WRAP_CONTENT);
        setViewHeight(header, ViewGroup.LayoutParams.WRAP_CONTENT);
        setViewHeight(webView, ViewGroup.LayoutParams.MATCH_PARENT);
        header.setAlpha(1f);
        compactRemaining.setAlpha(1f);
        compactRemaining.setVisibility(headerVisible ? View.GONE : View.VISIBLE);
        if (browser != null) browser.setTopStatusInset(headerVisible ? 0 : feedTopInset);
    }

    private void resumeHeaderAnimation() {
        if (headerAnimator != null && headerAnimator.isPaused()) headerAnimator.resume();
    }

    private static void setViewHeight(View view, int height) {
        ViewGroup.LayoutParams params = view.getLayoutParams();
        if (params.height == height) return;
        params.height = height;
        view.setLayoutParams(params);
    }

    private void updateNavigationBackdropForScroll(int y) {
        int delta = y - navigationScrollAnchor;
        if (Math.abs(delta) < dp(12)) return;
        navigationScrollAnchor = y;
        navigationDirectionTracked = true;
        updateNavigationBackdropDirection(Integer.signum(delta));
    }

    private void updateNavigationBackdropDirection(int direction) {
        if (direction < 0 || !usage.isScreensLocked()) {
            systemBars.fadeNavigationBackdrop(direction < 0, true);
        }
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
        addMenuItem(content, menu, 3, "Settings", false, this::openSettings);
        if (!settingsOpen && !usage.isTimeLocked() && preferences.isSnapshotCaptureEnabled()) {
            addMenuItem(content, menu, 3, "Capture test snapshot", false, () -> capture(webView));
        }
        menu.showAsDropDown(anchor, -dp(4), dp(2), Gravity.START);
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
        showHeader();
        if (usage.isTimeLocked()) showTimeLock();
        else browser.loadSite(site);
    }

    private void activateSite(SocialSite site) {
        showingTimeLock = false;
        scrollNoticeVisible = false;
        preferences.setSelectedSite(site);
        usage.selectSite(preferences);
        usage.onResume(resumed && !settingsOpen);
        updateChromeBackground();
        updateSystemBars();
    }

    private void openSettings() {
        if (settingsOpen) return;
        settingsOpen = true;
        updateChromeBackground();
        showHeader();
        feed.setVisibility(View.GONE);
        usage.onPause();
        updateCounters();
        settingsPanel = SettingsPanel.create(this, preferences, usage, new SettingsPanel.Listener() {
            @Override public void onAdvancedSettings() { openAdvancedSettings(); }
            @Override public void onFilterChanged() { browser.injectFilters(); }
            @Override public void onResetSettings() {
                preferences.resetServiceSettings();
                usage.selectSite(preferences);
                closeSettings(false);
                openSettings();
                Toast.makeText(SocialFocusActivity.this, "Default settings restored", Toast.LENGTH_SHORT).show();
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
        feed.setVisibility(View.VISIBLE);
        if (resumeTimer) {
            usage.onResume(resumed);
            if (usage.isTimeLocked()) showTimeLock();
        }
        if (browser != null) browser.injectFilters();
        updateSystemBars();
    }

    private void showTimeLock() {
        if (showingTimeLock) return;
        showingTimeLock = true;
        updateChromeBackground();
        showHeader();
        updateSystemBars();
        webView.loadDataWithBaseURL(null, lockHtml("Daily browsing time reached"), "text/html", "UTF-8", null);
    }

    private void showScrollLimitNotice() {
        if (!usage.isScreensLocked() || scrollNoticeVisible) return;
        scrollNoticeVisible = true;
        if (!headerVisible) {
            Toast.makeText(this, "Feed scroll limit reached", Toast.LENGTH_SHORT).show();
        }
        updateCounters();
        handler.removeCallbacks(hideScrollNotice);
        handler.postDelayed(hideScrollNotice, 3500);
    }

    private String lockHtml(String title) {
        return "<html><meta name='color-scheme' content='light dark'><meta name='viewport' content='width=device-width,initial-scale=1'><body style='margin:0;background:" + cssColor(R.color.surface)
                + ";color:" + cssColor(R.color.primary_text) + ";font:16px sans-serif;display:grid;place-items:center;height:100vh;text-align:center'><main><h1>"
                + title + "</h1><p>Your limit resets at local midnight.</p></main></body></html>";
    }

    private String cssColor(int colorResource) {
        return String.format(Locale.ROOT, "#%06x", getColor(colorResource) & 0xFFFFFF);
    }

    private void updateCounters() {
        if (remaining == null || usage == null) return;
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
        long screensLeft = usage.getScreensLeft();
        Locale locale = Locale.getDefault();
        String time = String.format(locale, "%02d:%02d",
                left / 60_000, (left / 1000) % 60);
        String screenCount = String.format(locale, "%d screens", screensLeft);
        String screens = usage.isScreenLimitEnabled() ? screenCount + " left" : "screen limit off";
        String counters = time + " left · " + screens;
        String status = scrollNoticeVisible
                ? time + " · " + screenCount + " · LIMIT REACHED"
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
        resumed = true;
        if (usage == null) return;
        usage.onResume(!settingsOpen);
        if (usage.isTimeLocked()) showTimeLock();
        else updateSystemBars();
    }

    @Override protected void onPause() {
        resumed = false;
        touchingFeed = false;
        trackingHeaderScroll = false;
        handler.removeCallbacks(settleHeader);
        setHeaderVisible(headerVisible, false);
        if (usage != null) usage.onPause();
        super.onPause();
    }

    @Override public void onBackPressed() {
        if (settingsOpen) closeSettings(true);
        else if (!usage.isTimeLocked() && browser != null && browser.canGoBack()) {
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
