package com.socialwrapper.focus;

import android.app.Activity;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.transition.ChangeBounds;
import android.transition.Fade;
import android.transition.TransitionManager;
import android.transition.TransitionSet;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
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

public final class MainActivity extends Activity implements SocialBrowser.PageListener {
    private static final int BACKGROUND_COLOR = 0xFF10111A;
    private static final int COMPACT_BADGE_COLOR = 0xE610111A;
    private static final long HEADER_TRANSITION_MS = 200;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private SocialPreferences preferences;
    private UsageManager usage;
    private SocialBrowser browser;
    private WebView webView;
    private LinearLayout root;
    private LinearLayout header;
    private FrameLayout feed;
    private TextView remaining;
    private TextView compactRemaining;
    private ScrollView settingsPanel;
    private int pageBackground = BACKGROUND_COLOR;
    private int chromeBackground = BACKGROUND_COLOR;
    private int statusBarHeight;
    private int headerScrollAnchor;
    private int headerSwipeDirection;
    private float feedTouchStartX;
    private float feedTouchStartY;
    private boolean headerVisible = true;
    private boolean xPage;
    private boolean settingsOpen;
    private boolean scrollNoticeVisible;
    private boolean trackingHeaderScroll;
    private boolean touchingFeed;
    private boolean viewportScrolled;

    private final Runnable settleHeader = this::updateHeaderVisibility;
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
        browser = new SocialBrowser(this, webView, preferences,
                usage::recordScroll, () -> handler.post(this::showScrollLimitNotice), this);
        setContentView(root);
        if (usage.isTimeLocked()) showTimeLock(); else browser.loadSite(0);
        updateCounters();
    }

    private void buildInterface() {
        Paint statusBarPaint = new Paint();
        statusBarPaint.setColor(Color.BLACK);
        root = new LinearLayout(this) {
            @Override protected void onDraw(Canvas canvas) {
                super.onDraw(canvas);
                if (xPage && statusBarHeight > 0) {
                    canvas.drawRect(0, 0, getWidth(), statusBarHeight, statusBarPaint);
                }
            }
        };
        root.setOrientation(LinearLayout.VERTICAL);
        root.setWillNotDraw(false);
        root.setBackgroundColor(BACKGROUND_COLOR);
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
        root.addView(header);

        webView = new WebView(this);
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
        feed.addView(webView, new FrameLayout.LayoutParams(-1, -1));

        compactRemaining = label("", 12, true, Color.WHITE);
        compactRemaining.setSingleLine(true);
        compactRemaining.setEllipsize(android.text.TextUtils.TruncateAt.END);
        compactRemaining.setPadding(dp(9), dp(3), dp(9), dp(3));
        GradientDrawable badge = new GradientDrawable();
        badge.setColor(COMPACT_BADGE_COLOR);
        badge.setCornerRadius(dp(12));
        compactRemaining.setBackground(badge);
        compactRemaining.setVisibility(View.GONE);
        FrameLayout.LayoutParams badgeParams = new FrameLayout.LayoutParams(
                -2, -2, Gravity.TOP | Gravity.END);
        badgeParams.setMargins(dp(10), dp(6), dp(10), 0);
        feed.addView(compactRemaining, badgeParams);
        root.addView(feed, new LinearLayout.LayoutParams(-1, 0, 1));
    }

    @Override public void onXPageChanged(boolean isXPage) {
        if (xPage == isXPage) return;
        xPage = isXPage;
        root.invalidate();
        updateSystemBars();
    }

    @Override public void onPageBackgroundChanged(int color) {
        pageBackground = color;
        updateChromeBackground();
    }

    private void updateChromeBackground() {
        int color = settingsOpen || usage.isTimeLocked() ? BACKGROUND_COLOR : pageBackground;
        if (chromeBackground == color) return;
        chromeBackground = color;
        root.setBackgroundColor(color);
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            getWindow().setBackgroundDrawable(new ColorDrawable(color));
        }
        updateStatusBarAppearance();
        updateCounters();
    }

    private boolean useDarkChromeText() {
        return 299 * Color.red(chromeBackground) + 587 * Color.green(chromeBackground)
                + 114 * Color.blue(chromeBackground) >= 128_000;
    }

    private WindowInsets applyFeedInsets(WindowInsets windowInsets) {
        int top = windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top;
        if (statusBarHeight != top) {
            statusBarHeight = top;
            root.invalidate();
        }
        int systemBars = WindowInsets.Type.systemBars();
        int safeTypes = systemBars | WindowInsets.Type.displayCutout();
        Insets safeInsets = windowInsets.getInsetsIgnoringVisibility(safeTypes);
        boolean immersive = isImmersiveFeed();
        int appliedTypes = safeTypes;
        Insets padding = safeInsets;
        if (immersive) {
            if (xPage) {
                padding = windowInsets.getInsetsIgnoringVisibility(safeTypes & ~WindowInsets.Type.navigationBars());
            } else {
                appliedTypes = systemBars;
                padding = windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.captionBar());
            }
        }
        if (settingsOpen) {
            appliedTypes |= WindowInsets.Type.ime();
            padding = Insets.max(padding, windowInsets.getInsets(WindowInsets.Type.ime()));
        }
        root.setPadding(padding.left, padding.top, padding.right, padding.bottom);

        FrameLayout.LayoutParams badgeParams = (FrameLayout.LayoutParams) compactRemaining.getLayoutParams();
        int left = dp(10) + Math.max(0, safeInsets.left - padding.left);
        int badgeTop = dp(6) + Math.max(0, safeInsets.top - padding.top);
        int right = dp(10) + Math.max(0, safeInsets.right - padding.right);
        if (badgeParams.leftMargin != left || badgeParams.topMargin != badgeTop || badgeParams.rightMargin != right) {
            badgeParams.setMargins(left, badgeTop, right, 0);
            compactRemaining.setLayoutParams(badgeParams);
        }
        return new WindowInsets.Builder(windowInsets).setInsets(appliedTypes, Insets.NONE).build();
    }

    private boolean isImmersiveFeed() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM
                && !headerVisible && !isInMultiWindowMode();
    }

    private void updateSystemBars() {
        if (header == null) return;
        updateStatusBarAppearance();
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return;
        WindowInsetsController controller = getWindow().getInsetsController();
        if (controller != null) {
            boolean immersive = isImmersiveFeed();
            controller.show(WindowInsets.Type.statusBars());
            if (immersive) {
                controller.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                controller.hide(WindowInsets.Type.navigationBars());
            } else {
                controller.show(WindowInsets.Type.navigationBars());
            }
        }
        root.requestApplyInsets();
    }

    private void updateStatusBarAppearance() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            getWindow().setStatusBarColor(xPage ? Color.BLACK : Color.TRANSPARENT);
        }
        boolean darkIcons = !xPage && useDarkChromeText();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null) {
                int lightStatus = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS;
                controller.setSystemBarsAppearance(darkIcons ? lightStatus : 0, lightStatus);
            }
        } else {
            View decor = getWindow().getDecorView();
            int flags = decor.getSystemUiVisibility();
            int lightStatus = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            decor.setSystemUiVisibility(darkIcons ? flags | lightStatus : flags & ~lightStatus);
        }
    }

    private void scheduleHeaderUpdate() {
        if (!trackingHeaderScroll || touchingFeed) return;
        handler.removeCallbacks(settleHeader);
        handler.postDelayed(settleHeader, 120);
    }

    private void beginHeaderTracking() {
        trackingHeaderScroll = true;
        headerScrollAnchor = webView.getScrollY();
        viewportScrolled = false;
        headerSwipeDirection = 0;
    }

    private void trackFeedTouch(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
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
                break;
            case MotionEvent.ACTION_CANCEL:
                touchingFeed = false;
                scheduleHeaderUpdate();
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
        if (!headerVisible && (direction < 0 || (viewportScrolled && y <= 0))) {
            setHeaderVisible(true, true);
        } else if (headerVisible && direction > 0 && !usage.isScreensLocked()) {
            setHeaderVisible(false, true);
        }
    }

    private void showHeader() {
        handler.removeCallbacks(settleHeader);
        trackingHeaderScroll = false;
        setHeaderVisible(true, false);
    }

    private void setHeaderVisible(boolean visible, boolean animate) {
        if (!animate) TransitionManager.endTransitions(root);
        if (headerVisible == visible) return;
        if (animate) {
            ChangeBounds feedBounds = new ChangeBounds();
            feedBounds.setResizeClip(true);
            feedBounds.addTarget(feed);
            TransitionManager.beginDelayedTransition(root, new TransitionSet()
                    .addTransition(feedBounds)
                    .addTransition(new Fade().addTarget(header).addTarget(compactRemaining))
                    .setDuration(HEADER_TRANSITION_MS)
                    .setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f)));
        }
        headerVisible = visible;
        header.setVisibility(visible ? View.VISIBLE : View.GONE);
        compactRemaining.setVisibility(visible ? View.GONE : View.VISIBLE);
        updateSystemBars();
        if (animate) browser.syncPageBackground();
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
        feed.setVisibility(View.VISIBLE);
        if (usage.isTimeLocked()) {
            showTimeLock();
            return;
        }
        if (wasSettingsOpen) usage.resumeAfterSettings();
        browser.loadSite(site);
    }

    private void openSettings() {
        settingsOpen = true;
        updateChromeBackground();
        showHeader();
        feed.setVisibility(View.GONE);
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
        updateChromeBackground();
        if (settingsPanel != null) {
            getSystemService(InputMethodManager.class)
                    .hideSoftInputFromWindow(settingsPanel.getWindowToken(), 0);
            root.removeView(settingsPanel);
        }
        settingsPanel = null;
        root.requestApplyInsets();
        feed.setVisibility(View.VISIBLE);
        if (resumeTimer && !usage.isTimeLocked()) usage.resumeAfterSettings();
        else if (resumeTimer && usage.isTimeLocked()) showTimeLock();
        if (browser != null) browser.injectFilters();
    }

    private void showTimeLock() {
        updateChromeBackground();
        showHeader();
        webView.loadDataWithBaseURL(null, lockHtml("Daily browsing time reached"), "text/html", "UTF-8", null);
    }

    private void showScrollLimitNotice() {
        if (!usage.isScreensLocked() || scrollNoticeVisible) return;
        scrollNoticeVisible = true;
        if (!headerVisible) {
            Toast.makeText(this, "Daily feed scroll limit reached", Toast.LENGTH_SHORT).show();
        }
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
        boolean darkText = useDarkChromeText();
        int color = scrollNoticeVisible
                ? (darkText ? 0xFF874105 : 0xFFFFBE60)
                : (darkText ? 0xFF26233F : 0xFFCCC9FF);
        if (remaining.getCurrentTextColor() != color) remaining.setTextColor(color);
        int badgeColor = scrollNoticeVisible ? 0xFFFFBE60 : Color.WHITE;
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
        if (usage == null) return;
        usage.onResume(!settingsOpen);
        if (usage.isTimeLocked()) showTimeLock();
    }

    @Override protected void onPause() {
        touchingFeed = false;
        trackingHeaderScroll = false;
        handler.removeCallbacks(settleHeader);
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
