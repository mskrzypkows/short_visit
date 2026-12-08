package com.socialwrapper.focus;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Base64;
import android.webkit.WebView;

import org.json.JSONObject;
import org.json.JSONTokener;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/** On-demand live capture on the persistent emulator. */
public final class CapturePageRunner extends Instrumentation {
    private JSONObject request;

    @Override public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        try {
            byte[] json = Base64.decode(arguments.getString("request"), Base64.URL_SAFE);
            request = new JSONObject(new String(json, StandardCharsets.UTF_8));
            start();
        } catch (Exception error) {
            finishWith("error", "Expected an encoded capture request.", Activity.RESULT_CANCELED);
        }
    }

    @Override public void onStart() {
        try {
            String url = request.getString("url");
            Uri uri = Uri.parse(url);
            SocialSite site = SocialSite.forHost(uri.getHost());
            if (site == null || !"https".equals(uri.getScheme()) || uri.getUserInfo() != null
                    || (uri.getPort() != -1 && uri.getPort() != 443)) {
                throw new IllegalArgumentException("Expected an HTTPS URL for a supported service.");
            }
            new SocialPreferences(getTargetContext()).setSelectedSite(site);
            MainActivity activity = (MainActivity) startActivitySync(new Intent(getTargetContext(), MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
            CompletableFuture<WebView> opened = new CompletableFuture<>();
            runOnMainSync(() -> {
                WebView page = activity.browsingPage();
                if (page != null) page.loadUrl(url);
                opened.complete(page);
            });
            WebView page = opened.get();
            if (page == null) throw new IllegalStateException("Browsing is locked for this service.");

            // Compare the unsanitized route inside WebView. The saved JSON deliberately masks IDs.
            String probe = "(() => { const url = new URL(" + JSONObject.quote(url) + ");"
                    + "const host = s => s.replace(/^www[.]/, '');"
                    + "const path = s => s.replace(/\\/$/, '');"
                    + "if (location.protocol !== url.protocol || host(location.host) !== host(url.host)"
                    + " || path(location.pathname) !== path(url.pathname)"
                    + " || (url.search && location.search !== url.search)"
                    + " || (url.hash && location.hash !== url.hash)) return 'redirect or navigation pending';"
                    + "if (document.documentURI.startsWith('chrome-error:')) return 'WebView network error';"
                    + "if (document.readyState === 'loading' || !document.body?.childElementCount)"
                    + " return 'waiting for page content';"
                    + "try { return document.querySelector(" + JSONObject.quote(request.getString("selector"))
                    + ") ? location.href : 'waiting for selector'; } catch { return 'invalid selector'; } })()";
            String readyUrl = awaitPage(page, probe);

            CompletableFuture<String> saved = new CompletableFuture<>();
            runOnMainSync(() -> {
                if (activity.browsingPage() != page) {
                    saved.completeExceptionally(new IllegalStateException("Browsing is locked."));
                    return;
                }
                if (!readyUrl.equals(page.getUrl())) {
                    saved.completeExceptionally(new IllegalStateException("Page changed before capture."));
                    return;
                }
                activity.capture(page, (name, error) -> {
                    if (error == null) saved.complete(name);
                    else saved.completeExceptionally(new IllegalStateException(error));
                });
            });
            finishWith("snapshot", saved.get(30, TimeUnit.SECONDS), Activity.RESULT_OK);
        } catch (Exception error) {
            finishWith("error", error.toString(), Activity.RESULT_CANCELED);
        }
    }

    private String awaitPage(WebView page, String probe) throws Exception {
        long deadline = SystemClock.elapsedRealtime() + request.getInt("timeout") * 1000L;
        String status;
        do {
            CompletableFuture<String> state = new CompletableFuture<>();
            runOnMainSync(() -> page.evaluateJavascript(probe, state::complete));
            status = String.valueOf(new JSONTokener(state.get(5, TimeUnit.SECONDS)).nextValue());
            if (status.startsWith("https://")) return status;
            if ("invalid selector".equals(status)) throw new IllegalArgumentException(status);
            SystemClock.sleep(300);
        } while (SystemClock.elapsedRealtime() < deadline);
        throw new IllegalStateException("Page timed out (" + status + "). Check sign-in, URL and connectivity.");
    }

    private void finishWith(String key, String value, int code) {
        Bundle result = new Bundle();
        result.putString(key, value);
        finish(code, result);
    }
}
