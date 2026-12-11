package com.socialwrapper.focus;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.io.IOException;

final class SocialBrowser {
    interface ScrollCallbacks {
        double onScroll(int site, double delta, double viewport);
    }

    interface PageListener {
        void onPageBackgroundChanged(int color);
        void onPageSiteChanged(SocialSite site);
        void onBottomComposerChanged(boolean pinned);
    }

    private final Activity activity;
    private final WebView webView;
    private final SocialPreferences preferences;
    private final ScrollCallbacks scrollCallbacks;
    private final Runnable onScrollLimitAttempt;
    private final PageListener pageListener;
    private final Handler mainThread = new Handler(Looper.getMainLooper());
    private final String pageFilters;
    private final String pageBackground;
    private final String topInset;
    private final String bottomComposer;
    private boolean scrollLocked;
    private int topStatusInset;

    SocialBrowser(Activity activity, WebView webView, SocialPreferences preferences,
                  ScrollCallbacks scrollCallbacks, Runnable onScrollLimitAttempt,
                  PageListener pageListener) {
        this.activity = activity;
        this.webView = webView;
        this.preferences = preferences;
        this.scrollCallbacks = scrollCallbacks;
        this.onScrollLimitAttempt = onScrollLimitAttempt;
        this.pageListener = pageListener;
        try {
            pageFilters = ScriptAsset.read(webView.getContext(), "page-filters.js");
            pageBackground = ScriptAsset.read(webView.getContext(), "page-background.js");
            topInset = ScriptAsset.read(webView.getContext(), "top-status-inset.js");
            bottomComposer = ScriptAsset.read(webView.getContext(), "bottom-composer.js");
        } catch (IOException error) {
            throw new IllegalStateException("Could not load bundled WebView scripts", error);
        }
        configure();
    }

    private void configure() {
        WebSettings settings = webView.getSettings();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            settings.setAlgorithmicDarkeningAllowed(true);
        }
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setMediaPlaybackRequiresUserGesture(true);
        settings.setSupportMultipleWindows(false);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true);
        webView.addJavascriptInterface(new ScrollBridge(), "FocusBridge");
        webView.setWebChromeClient(new WebChromeClient());
        webView.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                String scheme = uri.getScheme();
                if (!request.isForMainFrame()
                        || !("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))) {
                    return false;
                }

                String host = uri.getHost();
                boolean redirect = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && request.isRedirect();
                if (host == null || SocialSite.forHost(host) != null || !request.hasGesture()
                        || redirect || !"GET".equalsIgnoreCase(request.getMethod())) {
                    return false;
                }

                try {
                    activity.startActivity(new Intent(Intent.ACTION_VIEW, uri));
                    return true;
                } catch (ActivityNotFoundException ignored) {
                    return false;
                }
            }

            @Override public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                pageListener.onPageSiteChanged(SocialSite.forHost(Uri.parse(url).getHost()));
                pageListener.onBottomComposerChanged(false);
            }

            @Override public void onPageCommitVisible(WebView view, String url) {
                if (!url.equals(view.getUrl())) return;
                applyFilters(true);
                syncPageBackground();
                if (topStatusInset > 0) injectTopStatusInset();
                watchBottomComposer();
            }

            @Override public void onPageFinished(WebView view, String url) {
                injectFilters();
                syncPageBackground();
                if (topStatusInset > 0) injectTopStatusInset();
                watchBottomComposer();
            }

            @Override public void doUpdateVisitedHistory(WebView view, String url, boolean isReload) {
                if (topStatusInset > 0) injectTopStatusInset();
                watchBottomComposer();
            }
        });
    }

    void loadSite(SocialSite site) {
        webView.loadUrl(site.homeUrl);
    }

    void syncPageBackground() {
        String url = webView.getUrl();
        if (url == null) return;
        webView.evaluateJavascript(pageBackground, value -> {
            if (!url.equals(webView.getUrl()) || value == null || value.equals("null")) return;
            try {
                int rgb = Integer.parseInt(value);
                if (rgb >= 0 && rgb <= 0xFFFFFF) {
                    pageListener.onPageBackgroundChanged(Color.BLACK | rgb);
                }
            } catch (NumberFormatException ignored) {
                // Keep the current backdrop if the page could not report a color.
            }
        });
    }

    void setTopStatusInset(int inset) {
        if (topStatusInset == inset) return;
        topStatusInset = inset;
        injectTopStatusInset();
    }

    private void injectTopStatusInset() {
        webView.evaluateJavascript(topInset + "(" + topStatusInset + ")", null);
    }

    private void watchBottomComposer() {
        webView.evaluateJavascript(bottomComposer, null);
    }

    void injectFilters() {
        applyFilters(false);
    }

    private void applyFilters(boolean playbackOnly) {
        webView.evaluateJavascript(pageFilters + "(" + preferences.filterSettingsJson() + ","
                + preferences.getSelectedSite().id + "," + scrollLocked + "," + playbackOnly + ")", null);
    }

    void setScrollLocked(boolean locked) {
        if (scrollLocked == locked) return;
        scrollLocked = locked;
        webView.evaluateJavascript(
                "window.__focusSetScrollLocked && window.__focusSetScrollLocked(" + locked + ")", null);
    }

    boolean canGoBack() { return webView.canGoBack(); }
    void goBack() { webView.goBack(); }

    private final class ScrollBridge {
        @JavascriptInterface public double onScroll(int site, double delta, double viewport) {
            return scrollCallbacks.onScroll(site, delta, viewport);
        }

        @JavascriptInterface public void onScrollLimitAttempt() {
            onScrollLimitAttempt.run();
        }

        @JavascriptInterface public void onBottomComposerChanged(boolean pinned) {
            mainThread.post(() -> pageListener.onBottomComposerChanged(pinned));
        }
    }
}
