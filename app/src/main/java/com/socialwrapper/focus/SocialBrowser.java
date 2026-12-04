package com.socialwrapper.focus;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

final class SocialBrowser {
    interface ScrollCallbacks {
        double onScroll(int site, double delta, double viewport);
    }

    interface PageListener {
        void onPageBackgroundChanged(int color);
        void onPageSiteChanged(SocialSite site);
    }

    private final Activity activity;
    private final WebView webView;
    private final SocialPreferences preferences;
    private final ScrollCallbacks scrollCallbacks;
    private final Runnable onScrollLimitAttempt;
    private final PageListener pageListener;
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
            }

            @Override public void onPageCommitVisible(WebView view, String url) {
                if (!url.equals(view.getUrl())) return;
                injectVideoPlaybackGuard();
                syncPageBackground();
                if (topStatusInset > 0) injectTopStatusInset();
            }

            @Override public void onPageFinished(WebView view, String url) {
                injectFilters();
                syncPageBackground();
                if (topStatusInset > 0) injectTopStatusInset();
            }

            @Override public void doUpdateVisitedHistory(WebView view, String url, boolean isReload) {
                if (topStatusInset > 0) injectTopStatusInset();
            }
        });
    }

    void loadSite(SocialSite site) {
        webView.loadUrl(site.homeUrl);
    }

    void syncPageBackground() {
        String url = webView.getUrl();
        if (url == null) return;
        webView.evaluateJavascript(PAGE_BACKGROUND_SCRIPT, value -> {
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
        webView.evaluateJavascript("(function(){const insetPixels=" + topStatusInset + ";"
                + TOP_STATUS_INSET_SCRIPT + "})();", null);
    }

    private static final String TOP_STATUS_INSET_SCRIPT = """
            let style = document.getElementById('focus-status-inset');
            if (!insetPixels) {
                if (style) style.remove();
                return;
            }
            if (!document.documentElement) return;
            const inset = insetPixels / (devicePixelRatio * (window.visualViewport?.scale || 1));
            const pinned = new Set();
            const controls = 'header,nav,[role="banner"],[role="navigation"],[role="tablist"],[data-testid="ScrollSnap-List"]';
            for (const control of document.querySelectorAll(controls)) {
                let header;
                for (let node = control; node && node !== document.body; node = node.parentElement) {
                    if (node.hasAttribute('data-focus-status-safe')) break;
                    const computed = getComputedStyle(node);
                    if (computed.position !== 'fixed' && computed.position !== 'sticky') continue;
                    const top = parseFloat(computed.top);
                    if (!(top >= -inset && top < inset)) continue;
                    const bounds = node.getBoundingClientRect();
                    if (bounds.top < inset && bounds.bottom > 0 && bounds.height <= innerHeight / 2) header = node;
                }
                if (header) pinned.add(header);
            }
            for (const header of pinned) header.setAttribute('data-focus-status-safe', '');
            if (!style) {
                style = document.createElement('style');
                style.id = 'focus-status-inset';
                (document.head || document.documentElement).appendChild(style);
            }
            const rule = '[data-focus-status-safe]{top:max(env(safe-area-inset-top,0px),'
                    + inset + 'px)!important}';
            if (style.textContent !== rule) style.textContent = rule;
            """;

    private static final String PAGE_BACKGROUND_SCRIPT = """
            (() => {
                const canvas = document.createElement('canvas');
                canvas.width = canvas.height = 1;
                const context = canvas.getContext('2d');
                if (!context) return null;
                context.fillStyle = '#fff';
                context.fillRect(0, 0, 1, 1);
                for (const element of [document.documentElement, document.body]) {
                    if (!element) continue;
                    context.fillStyle = getComputedStyle(element).backgroundColor;
                    context.fillRect(0, 0, 1, 1);
                }
                const [red, green, blue] = context.getImageData(0, 0, 1, 1).data;
                return (red << 16) | (green << 8) | blue;
            })()
            """;

    void injectFilters() {
        String script = "(function(){"
                + "const first=!window.__focusInstalled;window.__focusInstalled=true;"
                + "const pref=" + preferences.filterSettingsJson() + ";"
                + "window.__focusVideoScrollEnabled=pref.blockVideoScroll;"
                + VIDEO_SITE_SCRIPT
                + "const hideVideos=videoSite&&pref.videos;"
                + "const css=[];if(pref.search)css.push('[data-testid*=\"AppTabBar_Explore_Link\"],a[href*=\"/explore\"],a[href*=\"/search\"],form[role=search]');"
                + "if(pref.trends)css.push('[data-testid=\"sidebarColumn\"], [aria-label*=\"Timeline: Explore\"]');"
                + "if(hideVideos)css.push('video,a[href*=\"/reel/\"],a[href*=\"/reels/\"],a[href*=\"/i/videos\"],a[href*=\"/videos/\"],a[href*=\"/watch\"],article:has(video),article:has([data-video-id]),[role=article]:has(video),[role=article]:has([data-video-id])');"
                + "let style=document.getElementById('focus-style');if(!style){style=document.createElement('style');style.id='focus-style';(document.head||document.documentElement).appendChild(style)}"
                + "const rules=(css.length?css.join(',')+'{display:none!important}':'')"
                + "+'html[data-focus-scroll-locked]{overflow-y:hidden!important;overscroll-behavior-y:none!important}';"
                + "if(style.textContent!==rules)style.textContent=rules;"
                + VIDEO_PLAYBACK_SCRIPT
                + "if(first){const siteId=" + preferences.getSelectedSite().id + ";" + SCROLL_SCRIPT + "}"
                + "window.__focusSetScrollLocked(" + scrollLocked + ");"
                + "})();";
        webView.evaluateJavascript(script, null);
    }

    private void injectVideoPlaybackGuard() {
        String script = "(function(){" + VIDEO_SITE_SCRIPT
                + "const hideVideos=videoSite&&" + preferences.getBoolean("hideVideos", true) + ";"
                + VIDEO_PLAYBACK_SCRIPT + "})();";
        webView.evaluateJavascript(script, null);
    }

    private static final String VIDEO_SITE_SCRIPT = """
            const xSite = /(^|\\.)(x\\.com|twitter\\.com)$/.test(location.hostname);
            const videoSite = xSite || /(^|\\.)(facebook\\.com|fb\\.com)$/.test(location.hostname);
            """;

    private static final String VIDEO_PLAYBACK_SCRIPT = """
            const wasHidingVideos = window.__focusHideVideos === true;
            window.__focusHideVideos = hideVideos;
            if (hideVideos && !window.__focusVideoPlaybackGuardInstalled) {
                window.__focusVideoPlaybackGuardInstalled = true;
                document.addEventListener('play', event => {
                    if (window.__focusHideVideos && event.target instanceof HTMLVideoElement
                            && !event.target.paused) event.target.pause();
                }, true);
            }
            if (hideVideos && !wasHidingVideos) {
                for (const video of document.querySelectorAll('video')) {
                    if (!video.paused || video.autoplay) video.pause();
                }
            }
            """;

    void setScrollLocked(boolean locked) {
        if (scrollLocked == locked) return;
        scrollLocked = locked;
        webView.evaluateJavascript(
                "window.__focusSetScrollLocked && window.__focusSetScrollLocked(" + locked + ")", null);
    }

    private static final String SCROLL_SCRIPT = """
            const bridge = window.FocusBridge;
            const root = document.documentElement;
            let locked = false;
            let lastY = window.scrollY;
            window.__focusSetScrollLocked = enabled => {
                if (enabled === locked) return;
                locked = enabled;
                lastY = window.scrollY;
                root.toggleAttribute('data-focus-scroll-locked', enabled);
            };
            window.addEventListener('scroll', () => {
                const y = window.scrollY;
                const delta = y - lastY;
                lastY = y;
                if (!locked && delta > 0 && bridge) {
                    const allowed = bridge.onScroll(siteId, delta, window.innerHeight);
                    if (allowed < 0) return;
                    window.__focusSetScrollLocked(true);
                    if (allowed < delta) window.scrollBy({top: allowed - delta, behavior: 'instant'});
                    bridge.onScrollLimitAttempt();
                }
            }, {passive: true});

            function isXVideoFeed(target) {
                if (/^\\/i\\/videos(\\/|$)/i.test(location.pathname)) return true;
                if (!/^\\/[^/]+\\/status\\/[^/]+\\/[^/]+/.test(location.pathname)) return false;
                // X can open its video feed in a fixed overlay on a post URL.
                for (let node = target; node && node !== root; node = node.parentElement) {
                    if (!(node instanceof Element)) continue;
                    const style = getComputedStyle(node);
                    if (style.position === 'fixed' && style.top === '0px' && style.bottom === '0px'
                            && node.querySelector('video:not(article video, [role="article"] video)')) return true;
                }
                return false;
            }

            function isVideoFeed(target) {
                if (!videoSite || !window.__focusVideoScrollEnabled) return false;
                const fullscreen = document.fullscreenElement;
                if (fullscreen?.matches('video') || fullscreen?.querySelector('video')) return true;
                if (xSite) return isXVideoFeed(target);
                if (/^\\/(reel|reels|watch|videos)(\\/|$)/i.test(location.pathname)) return true;
                for (const video of document.querySelectorAll('video')) {
                    const rect = video.getBoundingClientRect();
                    if (rect.width >= innerWidth * .75 && rect.height >= innerHeight * .65
                            && rect.bottom > 0 && rect.top < innerHeight) return true;
                }
                return false;
            }

            function isInsideScroller(target) {
                for (let node = target; node && node !== root; node = node.parentElement) {
                    if (node !== document.scrollingElement && node.scrollHeight > node.clientHeight
                            && /^(auto|scroll|overlay)$/.test(getComputedStyle(node).overflowY)) return true;
                }
                return false;
            }

            function scrollUp(distance) {
                if (window.scrollY > 0) window.scrollBy({top: -distance, behavior: 'instant'});
            }

            let touchStart;
            let lastTouchY;
            let vertical;
            let blockedVideo;
            let nestedScroller;
            let notified;
            document.addEventListener('touchstart', event => {
                touchStart = event.touches.length === 1 ? event.touches[0] : null;
                if (!touchStart) return;
                lastTouchY = touchStart.clientY;
                vertical = undefined;
                blockedVideo = false;
                nestedScroller = undefined;
                notified = false;
            }, {capture: true, passive: true});
            document.addEventListener('touchmove', event => {
                if (!touchStart || event.touches.length !== 1) return;
                const {clientX, clientY} = event.touches[0];
                const distance = clientY - lastTouchY;
                lastTouchY = clientY;
                if (vertical === undefined) {
                    const dx = Math.abs(clientX - touchStart.clientX);
                    const dy = Math.abs(clientY - touchStart.clientY);
                    if (Math.max(dx, dy) < 6) return;
                    vertical = dy > dx;
                    if (vertical) blockedVideo = isVideoFeed(event.target);
                }
                if (!vertical || !event.cancelable) return;
                if (blockedVideo) {
                    event.preventDefault();
                    return;
                }
                if (!locked) return;
                if (nestedScroller === undefined) nestedScroller = isInsideScroller(event.target);
                if (nestedScroller) return;
                event.preventDefault();
                // The locked viewport can only move upward, even if a drag changes direction.
                if (distance > 0) scrollUp(distance);
                if (distance < 0 && !notified && bridge) {
                    notified = true;
                    bridge.onScrollLimitAttempt();
                }
            }, {capture: true, passive: false});
            document.addEventListener('wheel', event => {
                if (!event.cancelable || event.ctrlKey || Math.abs(event.deltaY) <= Math.abs(event.deltaX)) return;
                if (isVideoFeed(event.target)) {
                    event.preventDefault();
                    return;
                }
                if (!locked || isInsideScroller(event.target)) return;
                event.preventDefault();
                if (event.deltaY < 0) {
                    const step = event.deltaMode === 1 ? 16 : event.deltaMode === 2 ? innerHeight : 1;
                    scrollUp(-event.deltaY * step);
                } else if (bridge) {
                    bridge.onScrollLimitAttempt();
                }
            }, {capture: true, passive: false});
            document.addEventListener('keydown', event => {
                if (!locked || event.defaultPrevented || event.ctrlKey || event.metaKey || event.altKey) return;
                const target = event.target;
                if (target?.isContentEditable || target?.closest?.('input, textarea, select, [role="textbox"]')
                        || isInsideScroller(target)) return;
                let distance;
                if (event.key === 'ArrowUp') distance = 40;
                else if (event.key === 'PageUp') distance = innerHeight;
                else if (event.key === 'Home') distance = window.scrollY;
                else return;
                event.preventDefault();
                scrollUp(distance);
            });
            """;

    boolean canGoBack() { return webView.canGoBack(); }
    void goBack() { webView.goBack(); }

    private final class ScrollBridge {
        @JavascriptInterface public double onScroll(int site, double delta, double viewport) {
            return scrollCallbacks.onScroll(site, delta, viewport);
        }

        @JavascriptInterface public void onScrollLimitAttempt() {
            onScrollLimitAttempt.run();
        }
    }
}
