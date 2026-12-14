package com.socialwrapper.focus;

import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.webkit.ValueCallback;
import android.webkit.WebView;
import android.widget.Toast;

public final class MainActivity extends SocialFocusActivity {
    private static final int STORAGE_PERMISSION_REQUEST = 1;

    private SnapshotCapture snapshots;
    private ValueCallback<Boolean> pendingCapture;

    interface SnapshotResult {
        void finished(String filename, String error);
    }

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        snapshots = new SnapshotCapture(getApplicationContext());
    }

    @Override void capture(WebView page) {
        capture(page, (filename, error) -> notifyUser(error != null ? error : getString(R.string.snapshot_saved, filename)));
    }

    void capture(WebView page, SnapshotResult report) {
        if (snapshots.isCapturing() || pendingCapture != null) {
            report.finished(null, getString(R.string.snapshot_in_progress));
            return;
        }
        String pageUrl = page.getUrl();
        if (!SnapshotCapture.supports(pageUrl)) {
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
        snapshots.capture(page, (filename, error) -> report.finished(filename, error == 0 ? null : getString(error)));
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode != STORAGE_PERMISSION_REQUEST) return;
        ValueCallback<Boolean> capture = pendingCapture;
        pendingCapture = null;
        if (capture != null) capture.onReceiveValue(results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED);
    }

    private void notifyUser(String message) {
        if (!isFinishing() && !isDestroyed()) Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }
}
