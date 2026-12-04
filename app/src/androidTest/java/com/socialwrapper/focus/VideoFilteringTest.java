package com.socialwrapper.focus;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.test.InstrumentationTestCase;
import android.webkit.WebView;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

@SuppressWarnings("deprecation")
public final class VideoFilteringTest extends InstrumentationTestCase {
    private static final String FACEBOOK_FIXTURE = "social-focus-facebook-1796392037557-b5e6a716.json";
    private static final String X_FIXTURE = "social-focus-x-1796391987297-628f3d23.json";
    private static final String PREFERENCES = "video_filter_test";
    private static final String VIDEO_STATE = """
            (() => {
                if (!document.getElementById('focus-style')) return null;

                const players = [...document.querySelectorAll('video')];
                const posts = [...document.querySelectorAll('article')];
                const videoPosts = posts.filter(post => post.querySelector('video'));
                const ordinaryPosts = posts.filter(post => !videoPosts.some(videoPost => videoPost.contains(post)));
                const visible = element => element.getClientRects().length > 0
                        && getComputedStyle(element).visibility === 'visible';
                return {
                    url: location.href,
                    players: players.length,
                    visiblePlayers: players.filter(visible).length,
                    firstPlayerDisplay: players.length ? getComputedStyle(players[0]).display : '',
                    videoPosts: videoPosts.length,
                    visibleVideoPosts: videoPosts.filter(visible).length,
                    ordinaryPosts: ordinaryPosts.length,
                    visibleOrdinaryPosts: ordinaryPosts.filter(visible).length
                };
            })()
            """;

    private Context preferencesContext;
    private WebView page;
    private SocialBrowser browser;
    private SocialPreferences preferences;

    public void testFacebookInlineVideoHidesAndReturns() throws Exception {
        JSONObject initial = loadFixture(SocialSite.FACEBOOK, FACEBOOK_FIXTURE);
        assertEquals("The fixture must exercise one inline video", 1, initial.getInt("players"));
        assertEquals("The video starts visible with hiding off", 1, initial.getInt("visiblePlayers"));

        JSONObject hidden = setVideoHiding(true);
        assertEquals("The video remains available for re-enabling", 1, hidden.getInt("players"));
        assertEquals("Video hiding must apply display:none to the player", "none", hidden.getString("firstPlayerDisplay"));
        assertEquals("The video takes up no visible layout", 0, hidden.getInt("visiblePlayers"));

        JSONObject restored = setVideoHiding(false);
        assertEquals("One inline video remains after restoring it", 1, restored.getInt("players"));
        assertEquals("The video returns when hiding is off", 1, restored.getInt("visiblePlayers"));
    }

    public void testXHidesVideoPostsAndKeepsOrdinaryPostsVisible() throws Exception {
        JSONObject initial = loadFixture(SocialSite.X, X_FIXTURE);
        int videoPosts = initial.getInt("videoPosts");
        int ordinaryPosts = initial.getInt("ordinaryPosts");
        assertTrue("The fixture must include video posts", videoPosts > 0);
        assertTrue("The fixture must include standalone non-video posts", ordinaryPosts > 0);
        assertEquals("All video posts start visible", videoPosts, initial.getInt("visibleVideoPosts"));
        assertEquals("All ordinary posts start visible", ordinaryPosts, initial.getInt("visibleOrdinaryPosts"));

        JSONObject hidden = setVideoHiding(true);
        assertEquals("All video posts remain in the DOM", videoPosts, hidden.getInt("videoPosts"));
        assertEquals("Video hiding must hide the whole post", 0, hidden.getInt("visibleVideoPosts"));
        assertEquals("Ordinary posts stay visible", ordinaryPosts, hidden.getInt("visibleOrdinaryPosts"));

        JSONObject restored = setVideoHiding(false);
        assertEquals("Video posts return when hiding is off", videoPosts, restored.getInt("visibleVideoPosts"));
        assertEquals("Ordinary posts are still visible", ordinaryPosts, restored.getInt("visibleOrdinaryPosts"));
    }

    private JSONObject loadFixture(SocialSite site, String fixture) throws Exception {
        Instrumentation instrumentation = getInstrumentation();
        Context context = instrumentation.getTargetContext();
        preferencesContext = new ContextWrapper(context) {
            @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                return super.getSharedPreferences(PREFERENCES, mode);
            }
        };
        JSONObject snapshot = readFixture(instrumentation.getContext(), fixture);
        String url = site.homeUrl;
        assertEquals("Snapshot must be from the " + site.displayName + " home feed", url,
                "https://" + snapshot.getString("hostname") + snapshot.getString("route"));
        String html = snapshot.getString("html");
        instrumentation.runOnMainSync(() -> {
            preferences = new SocialPreferences(preferencesContext);
            preferences.setBoolean("hideVideos", false);
            page = new WebView(context);
            page.getSettings().setBlockNetworkLoads(true);
            // The test only loads the fixture and never follows an external link.
            browser = new SocialBrowser(new Activity(), page, preferences, (delta, viewport) -> -1,
                    () -> {}, new SocialBrowser.PageListener() {
                @Override public void onPageBackgroundChanged(int color) {}
                @Override public void onPageSiteChanged(SocialSite site) {}
            });
            page.loadDataWithBaseURL(url, html, "text/html", "UTF-8", url);
        });

        long deadline = SystemClock.uptimeMillis() + 10_000;
        do {
            String result = evaluateVideoState();
            if (result != null && !result.equals("null")) {
                JSONObject state = new JSONObject(result);
                assertEquals("The filter must run on the original site URL", url, state.getString("url"));
                return state;
            }
            SystemClock.sleep(50);
        } while (SystemClock.uptimeMillis() < deadline);
        throw new AssertionError("Social Focus filters did not load in the " + site.displayName + " fixture");
    }

    @Override protected void tearDown() throws Exception {
        try {
            if (page != null) getInstrumentation().runOnMainSync(page::destroy);
            if (preferencesContext != null) {
                preferencesContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit().clear().commit();
            }
        } finally {
            super.tearDown();
        }
    }

    private JSONObject setVideoHiding(boolean enabled) throws Exception {
        getInstrumentation().runOnMainSync(() -> {
            preferences.setBoolean("hideVideos", enabled);
            browser.injectFilters();
        });
        return new JSONObject(evaluateVideoState());
    }

    private String evaluateVideoState() throws InterruptedException {
        CountDownLatch finished = new CountDownLatch(1);
        AtomicReference<String> result = new AtomicReference<>();
        getInstrumentation().runOnMainSync(() -> page.evaluateJavascript(VIDEO_STATE, value -> {
            result.set(value);
            finished.countDown();
        }));
        assertTrue("WebView did not return video and post visibility", finished.await(5, TimeUnit.SECONDS));
        return result.get();
    }

    private static JSONObject readFixture(Context context, String fixture) throws Exception {
        try (InputStream input = context.getAssets().open(fixture)) {
            ByteArrayOutputStream result = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) result.write(buffer, 0, count);
            return new JSONObject(new String(result.toByteArray(), StandardCharsets.UTF_8));
        }
    }
}
