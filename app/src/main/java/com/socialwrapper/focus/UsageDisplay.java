package com.socialwrapper.focus;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.webkit.WebView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

final class UsageDisplay {
    private final Context context;
    private final Locale appLocale;
    private final Runnable refresh;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final TextView remaining;
    private final TextView compactRemaining;
    private boolean scrollNoticeVisible;
    private final Runnable hideScrollNotice = this::expireScrollNotice;

    UsageDisplay(LinearLayout header, Locale appLocale, Runnable refresh) {
        this.context = header.getContext();
        this.appLocale = appLocale;
        this.refresh = refresh;
        remaining = label(13, Color.rgb(204, 201, 255));
        remaining.setSingleLine(true);
        remaining.setEllipsize(TextUtils.TruncateAt.END);
        remaining.setPadding(dp(12), dp(8), 0, dp(8));
        header.addView(remaining, new LinearLayout.LayoutParams(0, -2, 1));
        compactRemaining = label(12, context.getColor(R.color.primary_text));
        compactRemaining.setSingleLine(true);
        compactRemaining.setEllipsize(TextUtils.TruncateAt.END);
        compactRemaining.setPadding(dp(9), dp(3), dp(9), dp(3));
        GradientDrawable badge = new GradientDrawable();
        badge.setColor(context.getColor(R.color.badge));
        badge.setCornerRadius(dp(12));
        compactRemaining.setBackground(badge);
    }

    TextView compactView() {
        return compactRemaining;
    }

    void showTimeLock(WebView webView) {
        webView.loadDataWithBaseURL(null, lockHtml(), "text/html", "UTF-8", null);
    }

    void showTimeLimitNotice() {
        Toast.makeText(context, R.string.daily_browsing_limit_reached, Toast.LENGTH_LONG).show();
    }

    void showScrollLimitNotice(boolean headerVisible) {
        if (scrollNoticeVisible) return;
        scrollNoticeVisible = true;
        if (!headerVisible) {
            Toast.makeText(context, R.string.feed_scroll_limit_reached, Toast.LENGTH_SHORT).show();
        }
        refresh.run();
        handler.postDelayed(hideScrollNotice, 3500);
    }

    void clearScrollNotice() {
        scrollNoticeVisible = false;
        handler.removeCallbacks(hideScrollNotice);
    }

    private void expireScrollNotice() {
        scrollNoticeVisible = false;
        refresh.run();
    }

    void render(long left, int screensLeft, boolean screenLimitEnabled, boolean screensLocked, boolean darkText) {
        if (scrollNoticeVisible && !screensLocked) clearScrollNotice();
        String time = String.format(appLocale, "%02d:%02d", left / 60_000, (left / 1000) % 60);
        String screenCount = context.getResources().getQuantityString(R.plurals.screens, screensLeft, screensLeft);
        String counters = screenLimitEnabled
                ? context.getString(R.string.time_and_screens_left, time, screenCount)
                : context.getString(R.string.time_left_no_screen_limit, time);
        String status = scrollNoticeVisible
                ? context.getString(R.string.screen_limit_notice, time, screenCount)
                : counters;
        if (!status.contentEquals(remaining.getText())) remaining.setText(status);
        if (!counters.contentEquals(compactRemaining.getText())) compactRemaining.setText(counters);
        int color = scrollNoticeVisible
                ? (darkText ? 0xFF874105 : 0xFFFFBE60)
                : (darkText ? 0xFF26233F : 0xFFCCC9FF);
        if (remaining.getCurrentTextColor() != color) remaining.setTextColor(color);
        int badgeColor = context.getColor(scrollNoticeVisible ? R.color.notice : R.color.primary_text);
        if (compactRemaining.getCurrentTextColor() != badgeColor) compactRemaining.setTextColor(badgeColor);
    }

    private String lockHtml() {
        return "<html lang='" + appLocale.getLanguage()
                + "'><meta name='color-scheme' content='light dark'><meta name='viewport' content='width=device-width,initial-scale=1'><body style='margin:0;background:" + cssColor(R.color.surface)
                + ";color:" + cssColor(R.color.primary_text) + ";font:16px sans-serif;display:grid;place-items:center;height:100vh;text-align:center'><main><h1>"
                + context.getString(R.string.daily_browsing_time_reached) + "</h1><p>"
                + context.getString(R.string.time_lock_reset_info) + "</p></main></body></html>";
    }

    private String cssColor(int colorResource) {
        return String.format(Locale.ROOT, "#%06x", context.getColor(colorResource) & 0xFFFFFF);
    }

    private TextView label(int size, int color) {
        TextView view = new TextView(context);
        view.setTextSize(size);
        view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        view.setTextColor(color);
        return view;
    }

    private int dp(int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
