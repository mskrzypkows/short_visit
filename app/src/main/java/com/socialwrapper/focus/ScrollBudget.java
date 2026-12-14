package com.socialwrapper.focus;

final class ScrollBudget {
    private static final long UNITS_PER_SCREEN = 1000;

    private long windowStart;
    private long screensUsed;

    void restore(long windowStart, long screensUsed) {
        this.windowStart = windowStart;
        this.screensUsed = screensUsed;
    }

    boolean refresh(long now, int resetMinutes) {
        long period = resetMinutes * 60_000L;
        if (windowStart == 0 || now < windowStart) {
            windowStart = now;
        } else if (now - windowStart >= period) {
            windowStart = now - (now - windowStart) % period;
            screensUsed = 0;
        } else {
            return false;
        }
        return true;
    }

    long windowStart() { return windowStart; }
    long screensUsed() { return screensUsed; }

    // Return the allowed distance when locking, or -1 to continue scrolling.
    double record(int screenLimit, double delta, double viewport) {
        long remaining = remainingUnits(screenLimit);
        if (remaining <= 0) return 0;
        double height = Math.max(1, viewport);
        long scrolled = Math.max(0, (long) Math.floor(delta / height * UNITS_PER_SCREEN));
        if (scrolled == 0) return -1;
        screensUsed += Math.min(remaining, scrolled);
        return scrolled >= remaining ? remaining * height / UNITS_PER_SCREEN : -1;
    }

    boolean isExhausted(int screenLimit) { return remainingUnits(screenLimit) <= 0; }

    long screensLeft(int screenLimit) {
        return Math.max(0, (remainingUnits(screenLimit) + UNITS_PER_SCREEN - 1) / UNITS_PER_SCREEN);
    }

    private long remainingUnits(int screenLimit) {
        return screenLimit * UNITS_PER_SCREEN - screensUsed;
    }
}
