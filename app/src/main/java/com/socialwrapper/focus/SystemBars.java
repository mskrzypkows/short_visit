package com.socialwrapper.focus;

import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Paint;
import android.os.Build;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.animation.PathInterpolator;

final class SystemBars {
    private static final long NAVIGATION_FADE_MS = 200;
    private static final int NAVIGATION_BACKDROP_ALPHA = 44;
    private static final boolean EDGE_TO_EDGE = Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM;

    record Layout(Insets padding, int feedTopInset, WindowInsets remainingInsets) {}

    private final Window window;
    private final View root;
    private final Paint paint = new Paint();
    private int statusBackground = Color.TRANSPARENT;
    private int statusBarHeight;
    private int navigationBarHeight;
    private boolean darkChrome;
    private boolean navigationBackdropVisible = true;
    private float navigationBackdropOpacity = 1f;
    private ValueAnimator navigationBackdropAnimator;

    SystemBars(Window window, View root, int fallbackNavigationColor) {
        this.window = window;
        this.root = root;
        if (!EDGE_TO_EDGE) {
            // Light navigation buttons are the only option through Android 7.1.
            window.setNavigationBarColor(Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    ? fallbackNavigationColor : Color.BLACK);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                View decor = window.getDecorView();
                int flags = decor.getSystemUiVisibility();
                int lightNav = View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                decor.setSystemUiVisibility(Color.luminance(fallbackNavigationColor) > 0.5
                        ? flags | lightNav : flags & ~lightNav);
            }
        }
    }

    void update(int statusBackground, boolean darkChrome) {
        if (this.statusBackground != statusBackground) {
            this.statusBackground = statusBackground;
            if (EDGE_TO_EDGE) {
                root.invalidate();
            } else {
                window.setStatusBarColor(statusBackground);
            }
        }
        updateAppearance(darkChrome);
        if (!EDGE_TO_EDGE) return;
        WindowInsetsController controller = window.getInsetsController();
        if (controller != null) {
            controller.show(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
        }
        root.requestApplyInsets();
    }

    void updateAppearance(boolean darkChrome) {
        this.darkChrome = darkChrome;
        boolean darkStatusIcons = statusBackground == Color.TRANSPARENT && darkChrome;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsetsController controller = window.getInsetsController();
            if (controller != null) {
                int lightStatus = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS;
                int appearance = darkStatusIcons ? lightStatus : 0;
                int mask = lightStatus;
                if (EDGE_TO_EDGE) {
                    int lightNavigation = WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                    mask |= lightNavigation;
                    if (darkChrome) appearance |= lightNavigation;
                }
                controller.setSystemBarsAppearance(appearance, mask);
            }
        } else {
            View decor = window.getDecorView();
            int flags = decor.getSystemUiVisibility();
            int lightStatus = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            decor.setSystemUiVisibility(darkStatusIcons ? flags | lightStatus : flags & ~lightStatus);
        }
    }

    Layout layout(WindowInsets windowInsets, boolean edgeToEdgeFeed, boolean includeKeyboard,
                  boolean padFeedBottom, boolean bottomComposerPinned) {
        int statusBars = WindowInsets.Type.statusBars();
        int navigationBars = WindowInsets.Type.navigationBars();
        int cutout = WindowInsets.Type.displayCutout();
        Insets navigation = windowInsets.getInsets(navigationBars);
        int statusHeight = windowInsets.getInsetsIgnoringVisibility(statusBars | cutout).top;
        if (statusBarHeight != statusHeight || navigationBarHeight != navigation.bottom) {
            statusBarHeight = statusHeight;
            navigationBarHeight = navigation.bottom;
            root.invalidate();
        }

        int safeTypes = WindowInsets.Type.systemBars() | cutout;
        Insets safeInsets = windowInsets.getInsetsIgnoringVisibility(safeTypes);
        int appliedTypes = safeTypes;
        Insets navigationButtons = Insets.min(navigation, windowInsets.getInsets(WindowInsets.Type.tappableElement()));
        Insets padding = edgeToEdgeFeed
                ? windowInsets.getInsetsIgnoringVisibility(safeTypes & ~navigationBars)
                : safeInsets;
        // A pinned composer must stay above the buttons, and the keyboard already lifts a focused one.
        boolean keepFeedBottomPadded = bottomComposerPinned && !windowInsets.isVisible(WindowInsets.Type.ime());
        if (edgeToEdgeFeed) {
            // Side-mounted buttons still need native padding in landscape.
            int top = statusBackground == Color.TRANSPARENT
                    ? windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.captionBar()).top
                    : safeInsets.top;
            padding = Insets.of(Math.max(padding.left, navigationButtons.left),
                    Math.max(top, navigationButtons.top), Math.max(padding.right, navigationButtons.right),
                    keepFeedBottomPadded || padFeedBottom && navigationBackdropVisible
                            ? safeInsets.bottom : padding.bottom);
        }
        if (includeKeyboard) {
            appliedTypes |= WindowInsets.Type.ime();
            padding = Insets.max(padding, windowInsets.getInsets(WindowInsets.Type.ime()));
        }

        int feedTopInset = Math.max(0, safeInsets.top - padding.top);
        WindowInsets.Builder remainingInsets = new WindowInsets.Builder(windowInsets)
                .setInsets(appliedTypes, Insets.NONE);
        if (edgeToEdgeFeed && feedTopInset > 0) {
            remainingInsets.setInsets(statusBars, Insets.of(0, feedTopInset, 0, 0));
        }
        if (edgeToEdgeFeed && navigationButtons.bottom > padding.bottom) {
            // Let websites position fixed controls above the buttons without shrinking the WebView.
            remainingInsets.setInsets(navigationBars,
                    Insets.of(0, 0, 0, navigationButtons.bottom - padding.bottom));
        }
        return new Layout(padding, feedTopInset, remainingInsets.build());
    }

    void draw(Canvas canvas, int width, int height) {
        // Android 15+ keeps the status bar transparent and lets the app paint behind it.
        if (statusBarHeight > 0 && statusBackground != Color.TRANSPARENT) {
            paint.setColor(statusBackground);
            canvas.drawRect(0, 0, width, statusBarHeight, paint);
        }
        if (navigationBarHeight > 0 && navigationBackdropOpacity > 0f) {
            paint.setColor(darkChrome ? Color.BLACK : Color.WHITE);
            paint.setAlpha(Math.round(NAVIGATION_BACKDROP_ALPHA * navigationBackdropOpacity));
            canvas.drawRect(0, height - navigationBarHeight, width, height, paint);
        }
    }

    void fadeNavigationBackdrop(boolean visible, boolean animate) {
        if (!EDGE_TO_EDGE || (animate && navigationBackdropVisible == visible)) return;
        if (navigationBackdropVisible != visible) {
            navigationBackdropVisible = visible;
            root.requestApplyInsets();
        }
        if (navigationBackdropAnimator != null) navigationBackdropAnimator.cancel();
        float targetOpacity = visible ? 1f : 0f;
        if (!animate || navigationBackdropOpacity == targetOpacity) {
            navigationBackdropOpacity = targetOpacity;
            root.invalidate();
            return;
        }
        navigationBackdropAnimator = ValueAnimator.ofFloat(navigationBackdropOpacity, targetOpacity);
        navigationBackdropAnimator.setDuration(NAVIGATION_FADE_MS);
        navigationBackdropAnimator.setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f));
        navigationBackdropAnimator.addUpdateListener(animation -> {
            navigationBackdropOpacity = (float) animation.getAnimatedValue();
            root.invalidate();
        });
        navigationBackdropAnimator.start();
    }
}
