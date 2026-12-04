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
import android.webkit.WebView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.Toast;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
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
    private Runnable pendingCapture;

    @Override void addPageMenuItems(LinearLayout content, PopupWindow menu, WebView page) {
        addMenuItem(content, menu, 3, "Capture test snapshot", false, () -> capture(page));
    }

    private void capture(WebView page) {
        if (captureInProgress || pendingCapture != null) {
            notifyUser("A snapshot is already in progress");
            return;
        }
        String pageUrl = page.getUrl();
        Uri uri = pageUrl == null ? Uri.EMPTY : Uri.parse(pageUrl);
        SocialSite site = SocialSite.forHost(uri.getHost());
        if (site == null || !"https".equalsIgnoreCase(uri.getScheme())) {
            notifyUser("Open an X, Facebook, or Instagram page first");
            return;
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q
                && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            pendingCapture = () -> {
                if (pageUrl.equals(page.getUrl())) capture(page);
                else notifyUser("The page changed. Try capturing it again.");
            };
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, STORAGE_PERMISSION_REQUEST);
            return;
        }

        String script;
        try (InputStreamReader input = new InputStreamReader(
                getAssets().open("capture-page.js"), StandardCharsets.UTF_8)) {
            StringBuilder contents = new StringBuilder();
            char[] buffer = new char[4096];
            int count;
            while ((count = input.read(buffer)) != -1) contents.append(buffer, 0, count);
            script = contents.toString();
        } catch (IOException error) {
            Log.w(TAG, "Could not read the capture script", error);
            notifyUser("Could not start the snapshot");
            return;
        }

        captureInProgress = true;
        page.evaluateJavascript(script, result -> {
            if (!pageUrl.equals(page.getUrl())) {
                finishCapture("The page changed. Try capturing it again.");
            } else if (result == null || result.equals("null")) {
                finishCapture("Could not capture this page. Wait for it to load and try again.");
            } else {
                long capturedAt = System.currentTimeMillis();
                PackageInfo webView = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                        ? WebView.getCurrentWebViewPackage() : null;
                String webViewVersion = webView == null ? null : webView.versionName;
                FILE_WRITER.execute(() -> saveCapture(result, site, uri.getHost(), capturedAt, webViewVersion));
            }
        });
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode != STORAGE_PERMISSION_REQUEST) return;
        Runnable capture = pendingCapture;
        pendingCapture = null;
        if (results.length == 0 || results[0] != PackageManager.PERMISSION_GRANTED) {
            notifyUser("Storage permission is required to save to Downloads");
        } else if (capture != null) {
            capture.run();
        }
    }

    private void saveCapture(String result, SocialSite site, String host, long capturedAt, String webViewVersion) {
        String message;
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
            String name = "social-focus-" + siteName + "-" + capturedAt + "-"
                    + UUID.randomUUID().toString().substring(0, 8) + ".json";
            byte[] data = snapshot.toString(2).getBytes(StandardCharsets.UTF_8);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) saveToDownloads(name, data);
            else saveToLegacyDownloads(name, data);
            message = "Saved to Downloads\n" + name;
        } catch (IOException | JSONException | RuntimeException error) {
            Log.w(TAG, "Snapshot could not be saved", error);
            message = "Could not save the snapshot to Downloads";
        }
        String status = message;
        runOnUiThread(() -> finishCapture(status));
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
        File pending = File.createTempFile(".social-focus-", ".tmp", downloads);
        try {
            try (OutputStream output = new FileOutputStream(pending)) {
                output.write(data);
            }
            if (!pending.renameTo(new File(downloads, name))) throw new IOException("Could not publish the download");
        } finally {
            if (pending.exists() && !pending.delete()) Log.w(TAG, "Could not remove the incomplete snapshot");
        }
    }

    private void finishCapture(String message) {
        captureInProgress = false;
        notifyUser(message);
    }

    private void notifyUser(String message) {
        if (!isFinishing() && !isDestroyed()) Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }
}
