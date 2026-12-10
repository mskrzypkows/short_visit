package com.socialwrapper.focus;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.util.Log;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class ReleaseUpdates {
    private static final String REPOSITORY = "mskrzypkows/short_visit";
    private static final String APK_NAME = "short-visit.apk";
    private static final Pattern VERSION = Pattern.compile("v?([0-9]{1,9})\\.([0-9]{1,9})\\.([0-9]{1,9})");
    private static final long CHECK_INTERVAL = TimeUnit.DAYS.toMillis(1);
    private static final Executor NETWORK = Executors.newSingleThreadExecutor();

    private record CheckResult(String tag, boolean failed) {}

    private final Activity activity;
    private final SharedPreferences preferences;
    private boolean resumed;
    private boolean checking;
    private boolean requested;
    private CheckResult pendingResult;
    private AlertDialog prompt;

    ReleaseUpdates(Activity activity) {
        this.activity = activity;
        preferences = activity.getSharedPreferences("release_updates", Activity.MODE_PRIVATE);
    }

    void onResume() {
        resumed = true;
        if (pendingResult != null) {
            showResult();
            return;
        }
        long lastCheck = preferences.getLong("lastCheck", 0);
        long now = System.currentTimeMillis();
        if (now < lastCheck || now - lastCheck >= CHECK_INTERVAL) check();
    }

    void onPause() {
        resumed = false;
    }

    void dismissPrompt() {
        if (prompt != null) prompt.dismiss();
    }

    void checkNow() {
        if (!requested) toast(R.string.checking_for_updates);
        requested = true;
        check();
    }

    private void check() {
        if (checking) return;
        checking = true;
        NETWORK.execute(() -> {
            CheckResult result = fetchLatest();
            activity.runOnUiThread(() -> {
                checking = false;
                if (activity.isFinishing() || activity.isDestroyed()) return;
                pendingResult = result;
                if (resumed) showResult();
            });
        });
    }

    private void showResult() {
        CheckResult result = pendingResult;
        pendingResult = null;
        boolean manual = requested;
        requested = false;
        preferences.edit().putLong("lastCheck", System.currentTimeMillis()).apply();
        String tag = result.tag();
        if (tag == null) {
            if (manual) toast(result.failed() ? R.string.update_check_failed : R.string.app_up_to_date);
            return;
        }
        if (!manual && tag.equals(preferences.getString("lastNotifiedTag", ""))) return;
        dismissPrompt();
        prompt = new AlertDialog.Builder(activity)
                .setTitle(R.string.update_available)
                .setMessage(activity.getString(R.string.update_available_message, tag.replaceFirst("^v", "")))
                .setNegativeButton(R.string.update_later, null)
                .setPositiveButton(R.string.download_apk, (dialog, which) -> openDownload(tag))
                .show();
        prompt.setOnDismissListener(dialog -> {
            if (prompt == dialog) prompt = null;
        });
        preferences.edit().putString("lastNotifiedTag", tag).apply();
    }

    private void openDownload(String tag) {
        Uri uri = Uri.parse("https://github.com/" + REPOSITORY + "/releases/download/" + tag + "/" + APK_NAME);
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW, uri));
        } catch (ActivityNotFoundException error) {
            toast(R.string.no_browser_for_update);
        }
    }

    private void toast(int message) {
        Toast.makeText(activity, message, Toast.LENGTH_SHORT).show();
    }

    private static CheckResult fetchLatest() {
        HttpURLConnection connection = null;
        try {
            URL url = new URL("https://api.github.com/repos/" + REPOSITORY + "/releases/latest");
            connection = (HttpURLConnection) url.openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(8_000);
            connection.setReadTimeout(8_000);
            connection.setRequestProperty("Accept", "application/vnd.github+json");
            connection.setRequestProperty("User-Agent", "ShortVisit/" + BuildConfig.VERSION_NAME);
            int status = connection.getResponseCode();
            if (status != HttpURLConnection.HTTP_OK) throw new IOException("GitHub returned HTTP " + status);
            try (InputStream input = connection.getInputStream()) {
                ByteArrayOutputStream data = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                for (int count; (count = input.read(buffer)) != -1; ) {
                    if (data.size() + count > 1024 * 1024) throw new IOException("Release metadata is too large");
                    data.write(buffer, 0, count);
                }
                JSONObject release = new JSONObject(new String(data.toByteArray(), StandardCharsets.UTF_8));
                return new CheckResult(findUpdate(release, BuildConfig.VERSION_NAME), false);
            }
        } catch (IOException | JSONException error) {
            Log.w("ReleaseUpdates", "GitHub update check failed", error);
            return new CheckResult(null, true);
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    static String findUpdate(JSONObject release, String installedVersion) throws JSONException {
        if (release.optBoolean("draft") || release.optBoolean("prerelease")) return null;
        String tag = release.getString("tag_name");
        if (compareVersions(tag, installedVersion) <= 0) return null;
        JSONArray assets = release.getJSONArray("assets");
        for (int index = 0; index < assets.length(); index++) {
            JSONObject asset = assets.getJSONObject(index);
            if (APK_NAME.equals(asset.optString("name")) && "uploaded".equals(asset.optString("state"))) {
                return tag;
            }
        }
        throw new JSONException("The latest release has no uploaded " + APK_NAME);
    }

    private static int compareVersions(String release, String installed) throws JSONException {
        Matcher available = VERSION.matcher(release);
        Matcher current = VERSION.matcher(installed);
        if (!available.matches() || !current.matches()) throw new JSONException("Unrecognized release version");
        for (int part = 1; part <= 3; part++) {
            int comparison = Integer.compare(Integer.parseInt(available.group(part)), Integer.parseInt(current.group(part)));
            if (comparison != 0) return comparison;
        }
        return 0;
    }
}
