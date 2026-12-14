package com.socialwrapper.focus;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.Log;
import android.webkit.WebView;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class SnapshotCapture {
    private static final String TAG = "PageSnapshot";
    private static final ExecutorService FILE_WRITER = Executors.newSingleThreadExecutor();

    interface Result {
        void finished(String filename, int error);
    }

    private final Context context;
    private final Handler mainThread = new Handler(Looper.getMainLooper());
    private boolean capturing;

    SnapshotCapture(Context context) {
        this.context = context;
    }

    static boolean supports(String url) {
        return siteForPage(url == null ? Uri.EMPTY : Uri.parse(url)) != null;
    }

    private static SocialSite siteForPage(Uri uri) {
        return "https".equalsIgnoreCase(uri.getScheme()) ? SocialSite.forHost(uri.getHost()) : null;
    }

    boolean isCapturing() {
        return capturing;
    }

    void capture(WebView page, Result report) {
        String pageUrl = page.getUrl();
        Uri uri = pageUrl == null ? Uri.EMPTY : Uri.parse(pageUrl);
        SocialSite site = siteForPage(uri);
        if (site == null) {
            report.finished(null, R.string.snapshot_open_supported_site);
            return;
        }
        String script;
        try {
            script = ScriptAsset.read(context, "capture-page.js");
        } catch (IOException error) {
            Log.w(TAG, "Could not read the capture script", error);
            report.finished(null, R.string.snapshot_could_not_start);
            return;
        }

        capturing = true;
        page.evaluateJavascript(script, result -> {
            if (!pageUrl.equals(page.getUrl())) {
                finishCapture(report, null, R.string.snapshot_page_changed);
            } else if (result == null || result.equals("null")) {
                finishCapture(report, null, R.string.snapshot_could_not_capture);
            } else {
                long capturedAt = System.currentTimeMillis();
                PackageInfo webView = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                        ? WebView.getCurrentWebViewPackage() : null;
                String webViewVersion = webView == null ? null : webView.versionName;
                FILE_WRITER.execute(() -> saveCapture(result, site, uri.getHost(), capturedAt, webViewVersion, report));
            }
        });
    }

    private void saveCapture(String result, SocialSite site, String host, long capturedAt, String webViewVersion,
                             Result report) {
        String name;
        try {
            JSONObject snapshot = new JSONObject(result);
            if (!host.equalsIgnoreCase(snapshot.getString("hostname")) || snapshot.getString("html").isEmpty()) {
                throw new IOException("Capture returned an unexpected page");
            }
            String siteName = site.name().toLowerCase(Locale.ROOT);
            snapshot.put("formatVersion", 1);
            snapshot.put("service", siteName);
            snapshot.put("capturedAtEpochMs", capturedAt);
            snapshot.put("webViewVersion", webViewVersion == null ? JSONObject.NULL : webViewVersion);
            name = "short-visit-" + siteName + "-" + capturedAt + "-"
                    + UUID.randomUUID().toString().substring(0, 8) + ".json";
            byte[] data = snapshot.toString(2).getBytes(StandardCharsets.UTF_8);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) saveToDownloads(name, data);
            else saveToLegacyDownloads(name, data);
        } catch (IOException | JSONException | RuntimeException error) {
            Log.w(TAG, "Snapshot could not be saved", error);
            mainThread.post(() -> finishCapture(report, null, R.string.snapshot_could_not_save));
            return;
        }
        mainThread.post(() -> finishCapture(report, name, 0));
    }

    private void saveToDownloads(String name, byte[] data) throws IOException {
        ContentResolver resolver = context.getContentResolver();
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        values.put(MediaStore.MediaColumns.MIME_TYPE, "application/json");
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri file = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
        if (file == null) throw new IOException("Could not create a download");
        try {
            try (OutputStream output = resolver.openOutputStream(file)) {
                if (output == null) throw new IOException("Could not open the download");
                output.write(data);
            }
            values.clear();
            values.put(MediaStore.MediaColumns.IS_PENDING, 0);
            if (resolver.update(file, values, null, null) != 1) throw new IOException("Could not publish the download");
        } catch (IOException | RuntimeException error) {
            try {
                resolver.delete(file, null, null);
            } catch (RuntimeException cleanupError) {
                error.addSuppressed(cleanupError);
            }
            throw error;
        }
    }

    @SuppressWarnings("deprecation")
    private static void saveToLegacyDownloads(String name, byte[] data) throws IOException {
        File downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        if (!downloads.isDirectory() && !downloads.mkdirs() && !downloads.isDirectory()) {
            throw new IOException("Could not open the Downloads directory");
        }
        File pending = File.createTempFile(".short-visit-", ".tmp", downloads);
        try {
            try (OutputStream output = new FileOutputStream(pending)) {
                output.write(data);
            }
            if (!pending.renameTo(new File(downloads, name))) throw new IOException("Could not publish the download");
        } finally {
            if (pending.exists() && !pending.delete()) Log.w(TAG, "Could not remove the incomplete snapshot");
        }
    }

    private void finishCapture(Result report, String name, int error) {
        capturing = false;
        report.finished(name, error);
    }
}
