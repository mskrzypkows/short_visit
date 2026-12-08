package com.socialwrapper.focus;

import android.graphics.Color;

import java.util.Locale;

enum SocialSite {
    // Keep these IDs stable for saved preferences and menu icons.
    X(0, "X", "https://x.com/home", Color.BLACK, "x.com", "twitter.com"),
    FACEBOOK(1, "Facebook", "https://www.facebook.com/", Color.TRANSPARENT, "facebook.com", "fb.com"),
    INSTAGRAM(2, "Instagram", "https://www.instagram.com/", Color.TRANSPARENT, "instagram.com"),
    LINKEDIN(3, "LinkedIn", "https://www.linkedin.com/feed/", Color.TRANSPARENT, "linkedin.com");

    final int id;
    final String displayName;
    final String homeUrl;
    final int statusBarBackground;
    private final String[] domains;

    SocialSite(int id, String displayName, String homeUrl, int statusBarBackground, String... domains) {
        this.id = id;
        this.displayName = displayName;
        this.homeUrl = homeUrl;
        this.statusBarBackground = statusBarBackground;
        this.domains = domains;
    }

    boolean supportsTrendsFilter() {
        return this == X;
    }

    static SocialSite forHost(String host) {
        if (host == null) return null;
        String normalized = host.toLowerCase(Locale.ROOT);
        for (SocialSite site : values()) {
            for (String domain : site.domains) {
                if (normalized.equals(domain) || normalized.endsWith("." + domain)) return site;
            }
        }
        return null;
    }
}
