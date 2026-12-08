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
    private static final String X_VIEWER_FIXTURE = "social-focus-x-1796400667360-0f22a9d5_full_screen_video.json";
    private static final String LINKEDIN_FIXTURE = "social-focus-linkedin-1796726750895-40504772.json";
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

    private static final String LINKEDIN_POST_STATE = """
            (() => {
                const posts = [...document.querySelectorAll('[data-testid="mainFeed"] [role="listitem"]')]
                        .filter(post => !post.parentElement.closest('[role="listitem"]'));
                const videoPosts = posts.filter(post => post.querySelector('video'));
                const ordinaryPosts = posts.filter(post => !post.querySelector('video'));
                const visible = element => element.getClientRects().length > 0
                        && getComputedStyle(element).visibility === 'visible';
                return {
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

    public void testXScrollsPastInlineVideoAndBlocksVideoFeed() throws Exception {
        loadFixture(SocialSite.X, X_FIXTURE);
        assertEquals("true", evaluate("""
                const player = document.querySelector('article video');
                // Reproduce a portrait embed large enough to fill most of the viewport.
                player.getBoundingClientRect = () => ({
                    width: innerWidth, height: innerHeight * .8, top: 0, bottom: innerHeight * .8
                });
                player.getBoundingClientRect().bottom > 0
                """));
        assertVerticalScrollBlocked(false);
        evaluate("history.pushState(null, '', '/_/status/_/_')");
        assertVerticalScrollBlocked(false);
        evaluate("history.pushState(null, '', '/i/videos/123')");
        assertVerticalScrollBlocked(true);
        getInstrumentation().runOnMainSync(() -> {
            preferences.setBoolean("blockVideoScroll", false);
            browser.injectFilters();
        });
        assertVerticalScrollBlocked(false);
    }

    public void testXPostVideoViewerBlocksVerticalScrolling() throws Exception {
        loadFixture(SocialSite.X, X_VIEWER_FIXTURE);
        assertVerticalScrollBlocked(true);
        getInstrumentation().runOnMainSync(() -> {
            preferences.setBoolean("blockVideoScroll", false);
            browser.injectFilters();
        });
        assertVerticalScrollBlocked(false);
    }

    public void testLinkedInHidesVideoPostsAndKeepsOrdinaryPostsVisible() throws Exception {
        loadFixture(SocialSite.LINKEDIN, LINKEDIN_FIXTURE);
        JSONObject initial = new JSONObject(evaluate(LINKEDIN_POST_STATE));
        int videoPosts = initial.getInt("videoPosts");
        int visibleOrdinaryPosts = initial.getInt("visibleOrdinaryPosts");
        assertTrue("The fixture must include video posts", videoPosts > 0);
        assertTrue("The fixture must include ordinary posts", visibleOrdinaryPosts > 0);
        assertEquals("All video posts start visible", videoPosts, initial.getInt("visibleVideoPosts"));

        setVideoHiding(true);
        JSONObject hidden = new JSONObject(evaluate(LINKEDIN_POST_STATE));
        assertEquals("All video posts remain in the DOM", videoPosts, hidden.getInt("videoPosts"));
        assertEquals("Video hiding must hide the whole post", 0, hidden.getInt("visibleVideoPosts"));
        assertEquals("Ordinary posts stay visible", visibleOrdinaryPosts, hidden.getInt("visibleOrdinaryPosts"));

        setVideoHiding(false);
        JSONObject restored = new JSONObject(evaluate(LINKEDIN_POST_STATE));
        assertEquals("Video posts return when hiding is off", videoPosts, restored.getInt("visibleVideoPosts"));
        assertEquals("Ordinary posts are still visible", visibleOrdinaryPosts, restored.getInt("visibleOrdinaryPosts"));
    }

    public void testLinkedInHidesSearchBoxAndKeepsPostSearchLinks() throws Exception {
        loadFixture(SocialSite.LINKEDIN, LINKEDIN_FIXTURE);
        String searchState = """
                (() => {
                    const visible = element => element.getClientRects().length > 0;
                    const count = selector => [...document.querySelectorAll(selector)].filter(visible).length;
                    return {searchBoxes: count('[role="search"]'), postLinks: count('[role="listitem"] a[href^="/search"]')};
                })()
                """;
        JSONObject initial = new JSONObject(evaluate(searchState));
        assertEquals("The fixture must include the search box", 1, initial.getInt("searchBoxes"));
        assertTrue("The fixture must include search links in posts", initial.getInt("postLinks") > 0);

        getInstrumentation().runOnMainSync(() -> {
            preferences.setBoolean("hideSearch", true);
            browser.injectFilters();
        });
        JSONObject hidden = new JSONObject(evaluate(searchState));
        assertEquals("The search box is hidden", 0, hidden.getInt("searchBoxes"));
        assertEquals("Hashtag and mention links in posts stay visible",
                initial.getInt("postLinks"), hidden.getInt("postLinks"));
    }

    public void testLinkedInPortraitVideoDoesNotBlockFeedScrolling() throws Exception {
        loadFixture(SocialSite.LINKEDIN, LINKEDIN_FIXTURE);
        assertEquals("true", evaluate("""
                const player = document.querySelector('video');
                player.getBoundingClientRect = () => ({
                    width: innerWidth, height: innerHeight * .8, top: 0, bottom: innerHeight * .8
                });
                player.getBoundingClientRect().bottom > 0
                """));
        assertVerticalScrollBlocked(false);
    }

    private void assertVerticalScrollBlocked(boolean blocked) throws Exception {
        JSONObject result = new JSONObject(evaluate("""
                (() => {
                    const target = document.querySelector('video');
                    function touch(type, y) {
                        const point = new Touch({identifier: 1, target, clientX: 20, clientY: y});
                        return target.dispatchEvent(new TouchEvent(type, {
                            bubbles: true, cancelable: true, touches: [point]
                        }));
                    }
                    touch('touchstart', 100);
                    return {
                        swipeBlocked: !touch('touchmove', 60),
                        wheelBlocked: !target.dispatchEvent(new WheelEvent('wheel', {
                            bubbles: true, cancelable: true, deltaY: 40
                        }))
                    };
                })()
                """));
        assertEquals("Vertical swipe cancellation", blocked, result.getBoolean("swipeBlocked"));
        assertEquals("Vertical wheel cancellation", blocked, result.getBoolean("wheelBlocked"));
    }

    private JSONObject loadFixture(SocialSite site, String fixture) throws Exception {
        Instrumentation instrumentation = getInstrumentation();
        Context context = instrumentation.getTargetContext();
        preferencesContext = new ContextWrapper(context) {
            @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                return super.getSharedPreferences(PREFERENCES + name, mode);
            }
        };
        JSONObject snapshot = readFixture(instrumentation.getContext(), fixture);
        String hostname = snapshot.getString("hostname");
        assertEquals(site, SocialSite.forHost(hostname));
        String url = "https://" + hostname + snapshot.getString("route");
        String html = snapshot.getString("html");
        instrumentation.runOnMainSync(() -> {
            preferences = new SocialPreferences(preferencesContext);
            preferences.setSelectedSite(site);
            page = new WebView(context);
            page.layout(0, 0, 400, 800);
            page.getSettings().setBlockNetworkLoads(true);
            // The test only loads the fixture and never follows an external link.
            browser = new SocialBrowser(new Activity(), page, preferences, (siteId, delta, viewport) -> -1,
                    () -> {}, new SocialBrowser.PageListener() {
                @Override public void onPageBackgroundChanged(int color) {}
                @Override public void onPageSiteChanged(SocialSite site) {}
            });
            page.loadDataWithBaseURL(url, html, "text/html", "UTF-8", url);
        });

        long deadline = SystemClock.uptimeMillis() + 10_000;
        do {
            String result = evaluate(VIDEO_STATE);
            if (result != null && !result.equals("null")) {
                JSONObject state = new JSONObject(result);
                assertEquals("The filter must run on the original site URL", url, state.getString("url"));
                return state;
            }
            SystemClock.sleep(50);
        } while (SystemClock.uptimeMillis() < deadline);
        throw new AssertionError("Short Visit filters did not load in the " + site.displayName + " fixture");
    }

    @Override protected void tearDown() throws Exception {
        try {
            if (page != null) getInstrumentation().runOnMainSync(page::destroy);
            if (preferencesContext != null) {
                preferencesContext.getSharedPreferences("social_focus", Context.MODE_PRIVATE).edit().clear().commit();
                for (SocialSite site : SocialSite.values()) preferences.forSite(site).edit().clear().commit();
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
        return new JSONObject(evaluate(VIDEO_STATE));
    }

    private String evaluate(String script) throws InterruptedException {
        CountDownLatch finished = new CountDownLatch(1);
        AtomicReference<String> result = new AtomicReference<>();
        getInstrumentation().runOnMainSync(() -> page.evaluateJavascript(script, value -> {
            result.set(value);
            finished.countDown();
        }));
        assertTrue("WebView did not return a script result", finished.await(5, TimeUnit.SECONDS));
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
