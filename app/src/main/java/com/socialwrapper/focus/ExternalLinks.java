package com.socialwrapper.focus;

import android.net.Uri;
import android.os.Build;
import android.webkit.WebResourceRequest;

final class ExternalLinks {
    private ExternalLinks() {}

    static boolean shouldOpenExternally(WebResourceRequest request) {
        if (!request.isForMainFrame() || !request.hasGesture() || !"GET".equalsIgnoreCase(request.getMethod())) {
            return false;
        }
        Uri uri = request.getUrl();
        String scheme = uri.getScheme();
        String host = uri.getHost();
        if (!("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))
                || host == null || SocialSite.forHost(host) != null) {
            return false;
        }
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.N || !request.isRedirect();
    }
}
