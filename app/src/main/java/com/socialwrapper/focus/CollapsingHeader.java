package com.socialwrapper.focus;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.PathInterpolator;
import android.webkit.WebView;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

final class CollapsingHeader {
    private static final long HEADER_TRANSITION_MS = 200;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final LinearLayout header;
    private final FrameLayout headerSlot;
    private final FrameLayout feed;
    private final TextView compactRemaining;
    private final WebView webView;
    private final SocialBrowser browser;
    private final UsageManager usage;
    private final SystemBars systemBars;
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
    private boolean trackingHeaderScroll;
    private boolean touchingFeed;
    private boolean viewportScrolled;

    private final Runnable settleHeader = this::updateHeaderVisibility;

    CollapsingHeader(LinearLayout root, LinearLayout header, TextView compactRemaining, WebView webView,
                     SocialBrowser browser, UsageManager usage, SystemBars systemBars) {
        this.header = header;
        this.compactRemaining = compactRemaining;
        this.webView = webView;
        this.browser = browser;
        this.usage = usage;
        this.systemBars = systemBars;
        headerSlot = new FrameLayout(root.getContext());
        headerSlot.addView(header, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        root.addView(headerSlot, new LinearLayout.LayoutParams(-1, -2));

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
        feed = new FrameLayout(root.getContext()) {
            @Override public boolean dispatchTouchEvent(MotionEvent event) {
                trackFeedTouch(event);
                return super.dispatchTouchEvent(event);
            }
        };
        feed.addView(webView, new FrameLayout.LayoutParams(-1, -1, Gravity.BOTTOM));

        compactRemaining.setVisibility(View.GONE);
        FrameLayout.LayoutParams badgeParams = new FrameLayout.LayoutParams(
                -2, -2, Gravity.TOP | Gravity.END);
        badgeParams.setMargins(dp(10), dp(6), dp(10), 0);
        feed.addView(compactRemaining, badgeParams);
        root.addView(feed, new LinearLayout.LayoutParams(-1, 0, 1));
    }

    boolean isVisible() {
        return headerVisible;
    }

    void setFeedVisible(boolean visible) {
        feed.setVisibility(visible ? View.VISIBLE : View.GONE);
    }

    void onPause() {
        touchingFeed = false;
        trackingHeaderScroll = false;
        handler.removeCallbacks(settleHeader);
        setHeaderVisible(headerVisible, false);
    }

    void setTopInset(int inset) {
        if (feedTopInset == inset) return;
        feedTopInset = inset;
        headerSlot.setPadding(0, inset, 0, 0);
        FrameLayout.LayoutParams badgeParams = (FrameLayout.LayoutParams) compactRemaining.getLayoutParams();
        badgeParams.topMargin = inset + dp(6);
        compactRemaining.setLayoutParams(badgeParams);
        if (!headerVisible || headerAnimator != null) {
            browser.setTopStatusInset(inset);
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
        if (feed.getVisibility() != View.VISIBLE || usage.isTimeLocked()) return;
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

    void show() {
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
        int width = feed.getWidth();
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
        browser.setTopStatusInset(headerVisible ? 0 : feedTopInset);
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

    private int dp(int value) {
        return Math.round(value * header.getResources().getDisplayMetrics().density);
    }
}
