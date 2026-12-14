package com.socialwrapper.focus;

enum UsageLimit {
    DAILY_MINUTES(25),
    FEED_SCREENS(50),
    RESET_MINUTES(60),
    FEED_LIMIT_ENABLED(1);

    final int defaultValue;

    UsageLimit(int defaultValue) {
        this.defaultValue = defaultValue;
    }
}
