package com.socialwrapper.focus;

import android.Manifest;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Log;
import android.webkit.ValueCallback;
import android.webkit.WebView;
import android.widget.Toast;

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

public final class MainActivity extends SocialFocusActivity {
    private static final String TAG = "PageSnapshot";
    private static final int STORAGE_PERMISSION_REQUEST = 1;
    private static final ExecutorService FILE_WRITER = Executors.newSingleThreadExecutor();

    private boolean captureInProgress;
    private ValueCallback<Boolean> pendingCapture;

    interface SnapshotResult {
        void finished(String filename, String error);
    }

    @Override void capture(WebView page) {
        capture(page, (filename, error) -> notifyUser(error != null ? error : getString(R.string.snapshot_saved, filename)));
    }

    void capture(WebView page, SnapshotResult report) {
        if (captureInProgress || pendingCapture != null) {
            report.finished(null, getString(R.string.snapshot_in_progress));
            return;
        }
        String pageUrl = page.getUrl();
        Uri uri = pageUrl == null ? Uri.EMPTY : Uri.parse(pageUrl);
        SocialSite site = SocialSite.forHost(uri.getHost());
        if (site == null || !"https".equalsIgnoreCase(uri.getScheme())) {
            report.finished(null, getString(R.string.snapshot_open_supported_site));
            return;
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q
                && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            pendingCapture = granted -> {
                if (!granted) report.finished(null, getString(R.string.snapshot_storage_permission_required));
                else if (pageUrl.equals(page.getUrl())) capture(page, report);
                else report.finished(null, getString(R.string.snapshot_page_changed));
            };
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, STORAGE_PERMISSION_REQUEST);
            return;
        }

        String script;
        try {
            script = ScriptAsset.read(this, "capture-page.js");
        } catch (IOException error) {
            Log.w(TAG, "Could not read the capture script", error);
            report.finished(null, getString(R.string.snapshot_could_not_start));
            return;
        }

        captureInProgress = true;
        page.evaluateJavascript(script, result -> {
            if (!pageUrl.equals(page.getUrl())) {
                finishCapture(report, null, getString(R.string.snapshot_page_changed));
            } else if (result == null || result.equals("null")) {
                finishCapture(report, null, getString(R.string.snapshot_could_not_capture));
            } else {
                long capturedAt = System.currentTimeMillis();
                PackageInfo webView = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                        ? WebView.getCurrentWebViewPackage() : null;
                String webViewVersion = webView == null ? null : webView.versionName;
                FILE_WRITER.execute(() -> saveCapture(result, site, uri.getHost(), capturedAt, webViewVersion, report));
            }
        });
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode != STORAGE_PERMISSION_REQUEST) return;
        ValueCallback<Boolean> capture = pendingCapture;
        pendingCapture = null;
        if (capture != null) capture.onReceiveValue(results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED);
    }

    private void saveCapture(String result, SocialSite site, String host, long capturedAt, String webViewVersion,
                             SnapshotResult report) {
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
            runOnUiThread(() -> finishCapture(report, null, getString(R.string.snapshot_could_not_save)));
            return;
        }
        runOnUiThread(() -> finishCapture(report, name, null));
    }

    private void saveToDownloads(String name, byte[] data) throws IOException {
        ContentResolver resolver = getContentResolver();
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

    private void finishCapture(SnapshotResult report, String name, String error) {
        captureInProgress = false;
        report.finished(name, error);
    }

    private void notifyUser(String message) {
        if (!isFinishing() && !isDestroyed()) Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }
}
