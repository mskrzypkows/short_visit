package com.socialwrapper.focus;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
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
        boolean onScroll(double delta, double viewport);
        void onScrollLimitAttempt();
    }

    private final Activity activity;
    private final WebView webView;
    private final SocialPreferences preferences;
    private final ScrollCallbacks scrollCallbacks;

    SocialBrowser(Activity activity, WebView webView, SocialPreferences preferences,
                  ScrollCallbacks scrollCallbacks) {
        this.activity = activity;
        this.webView = webView;
        this.preferences = preferences;
        this.scrollCallbacks = scrollCallbacks;
        configure();
    }

    private void configure() {
        WebSettings settings = webView.getSettings();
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
                if (host == null || isSocialHost(host) || !request.hasGesture()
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

            @Override public void onPageFinished(WebView view, String url) {
                injectFilters();
            }
        });
    }

    private boolean isSocialHost(String host) {
        return host.equals("x.com") || host.endsWith(".x.com") || host.equals("twitter.com") || host.endsWith(".twitter.com")
                || host.equals("facebook.com") || host.endsWith(".facebook.com") || host.equals("fb.com") || host.endsWith(".fb.com")
                || host.equals("instagram.com") || host.endsWith(".instagram.com");
    }

    void loadSite(int site) {
        webView.loadUrl(SocialPreferences.URLS[site]);
    }

    void injectFilters() {
        String script = "(function(){"
                + "const first=!window.__focusInstalled;window.__focusInstalled=true;"
                + "const native=window.FocusBridge;let sentY=window.scrollY,locked=false;"
                + "const pref=" + preferences.filterSettingsJson() + ";"
                + "window.__focusVideoScrollEnabled=pref.blockVideoScroll;"
                + "const host=location.hostname,videoSite=host==='x.com'||host.endsWith('.x.com')||host==='twitter.com'||host.endsWith('.twitter.com')||host==='facebook.com'||host.endsWith('.facebook.com')||host==='fb.com'||host.endsWith('.fb.com');"
                + "const css=[];if(pref.search)css.push('[data-testid*=\"AppTabBar_Explore_Link\"],a[href*=\"/explore\"],a[href*=\"/search\"],form[role=search]');"
                + "if(pref.trends)css.push('[data-testid=\"sidebarColumn\"], [aria-label*=\"Timeline: Explore\"]');"
                + "if(pref.videos&&videoSite)css.push('a[href*=\"/reel/\"],a[href*=\"/reels/\"],a[href*=\"/i/videos\"],a[href*=\"/videos/\"],a[href*=\"/watch\"],article:has(video),article:has([data-video-id]),[role=article]:has(video),[role=article]:has([data-video-id])');"
                + "let style=document.getElementById('focus-style');if(!style){style=document.createElement('style');style.id='focus-style';(document.head||document.documentElement).appendChild(style)}"
                + "style.textContent=css.join(',')+'{display:none!important}';"
                + "if(first)window.addEventListener('scroll',function(){let y=window.scrollY,delta=y-sentY;if(locked){if(delta>0){window.scrollTo(0,sentY);if(native)native.onScrollLimitAttempt()}else{sentY=y}return}if(delta>0&&native&&native.onScroll(delta,Math.max(1,window.innerHeight))){locked=true;window.scrollTo(0,sentY);return}sentY=y}, {passive:true});"
                + "if(first){let touchX=0,touchY=0;const videoFeed=()=>{if(!videoSite)return false;if(document.fullscreenElement&&document.fullscreenElement.tagName==='VIDEO')return true;if(/^\\/(reel|reels|watch|videos)(\\/|$)/i.test(location.pathname)||/^\\/i\\/videos(\\/|$)/i.test(location.pathname))return true;for(const v of document.querySelectorAll('video')){const r=v.getBoundingClientRect();if(r.width>=innerWidth*.75&&r.height>=innerHeight*.65&&r.bottom>0&&r.top<innerHeight)return true}return false};document.addEventListener('touchstart',e=>{if(e.touches.length){touchX=e.touches[0].clientX;touchY=e.touches[0].clientY}},{capture:true,passive:true});document.addEventListener('touchmove',e=>{if(!window.__focusVideoScrollEnabled||!videoFeed()||!e.cancelable||!e.touches.length)return;const dx=e.touches[0].clientX-touchX,dy=e.touches[0].clientY-touchY;if(Math.abs(dy)>Math.abs(dx))e.preventDefault()},{capture:true,passive:false});document.addEventListener('wheel',e=>{if(window.__focusVideoScrollEnabled&&videoFeed()&&Math.abs(e.deltaY)>Math.abs(e.deltaX))e.preventDefault()},{capture:true,passive:false})}"
                + "})();";
        webView.evaluateJavascript(script, null);
    }

    boolean canGoBack() { return webView.canGoBack(); }
    void goBack() { webView.goBack(); }

    private final class ScrollBridge {
        @JavascriptInterface public boolean onScroll(double delta, double viewport) {
            return scrollCallbacks.onScroll(delta, viewport);
        }

        @JavascriptInterface public void onScrollLimitAttempt() {
            scrollCallbacks.onScrollLimitAttempt();
        }
    }
}
