package com.socialwrapper.focus;

import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

final class DailyUsage {
    private static final long INACTIVE = -1;

    private long usedMillis;
    private long foregroundStartedElapsed = INACTIVE;
    private long dayStart;
    private long nextMidnight;
    private TimeZone dayTimeZone;
    private String currentDate;

    void restore(long usedMillis) {
        this.usedMillis = usedMillis;
        foregroundStartedElapsed = INACTIVE;
    }

    boolean isCurrentDay(long now, TimeZone timeZone) {
        return now >= dayStart && now < nextMidnight && timeZone.equals(dayTimeZone);
    }

    boolean refreshDay(long now, TimeZone timeZone, String savedDate, long elapsedNow) {
        dayTimeZone = timeZone;
        Calendar midnight = Calendar.getInstance(timeZone, Locale.US);
        midnight.setTimeInMillis(now);
        setMidnight(midnight);
        dayStart = midnight.getTimeInMillis();
        currentDate = dateFormat(timeZone).format(new Date(now));
        midnight.add(Calendar.DAY_OF_MONTH, 1);
        setMidnight(midnight);
        nextMidnight = midnight.getTimeInMillis();
        if (currentDate.equals(savedDate)) return false;

        usedMillis = 0;
        if (foregroundStartedElapsed != INACTIVE) {
            // Charge at most the active session and the part of it since local midnight.
            foregroundStartedElapsed = Math.max(foregroundStartedElapsed, elapsedNow - (now - dayStart));
        }
        return true;
    }

    static Long midnightAfter(String date, TimeZone timeZone) {
        Date day = dateFormat(timeZone).parse(date, new ParsePosition(0));
        if (day == null) return null;
        Calendar midnight = Calendar.getInstance(timeZone, Locale.US);
        midnight.setTime(day);
        midnight.add(Calendar.DAY_OF_MONTH, 1);
        setMidnight(midnight);
        return midnight.getTimeInMillis();
    }

    private static SimpleDateFormat dateFormat(TimeZone timeZone) {
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        format.setTimeZone(timeZone);
        return format;
    }

    private static void setMidnight(Calendar calendar) {
        calendar.set(Calendar.HOUR_OF_DAY, 0);
        calendar.set(Calendar.MINUTE, 0);
        calendar.set(Calendar.SECOND, 0);
        calendar.set(Calendar.MILLISECOND, 0);
    }

    String currentDate() { return currentDate; }

    void start(long elapsedNow) {
        if (foregroundStartedElapsed == INACTIVE) foregroundStartedElapsed = elapsedNow;
    }

    long stop(long elapsedNow) {
        usedMillis += elapsed(elapsedNow);
        foregroundStartedElapsed = INACTIVE;
        return usedMillis;
    }

    long elapsed(long elapsedNow) {
        return foregroundStartedElapsed == INACTIVE ? 0 : elapsedNow - foregroundStartedElapsed;
    }

    long remaining(int dailyMinutes, long elapsed) {
        return Math.max(0, dailyMinutes * 60_000L - usedMillis - elapsed);
    }
}
