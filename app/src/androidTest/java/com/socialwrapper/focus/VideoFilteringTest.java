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
    private static final String FACEBOOK_COMMENTS_FIXTURE = "short-visit-facebook-1796909951980-cdde8822.json";
    private static final String FACEBOOK_TALL_VIDEO_FIXTURE = "short-visit-facebook-1797068073083-49b15495.json";
    private static final String X_FIXTURE = "social-focus-x-1796391987297-628f3d23.json";
    private static final String X_VIEWER_FIXTURE = "social-focus-x-1796400667360-0f22a9d5_full_screen_video.json";
    private static final String LINKEDIN_FIXTURE = "social-focus-linkedin-1796726750895-40504772.json";
    private static final String LINKEDIN_COMMENTS_FIXTURE = "short-visit-linkedin-1796978309687-75793c69.json";
    private static final String INSTAGRAM_FIXTURE = "social-focus-instagram-1796733070756-09e7c056.json";
    private static final String INSTAGRAM_CAROUSEL_FIXTURE = "social-focus-instagram-1796739090610_carousels.json";
    private static final String INSTAGRAM_LONG_FEED_FIXTURE = "social-focus-instagram-1796739571247-32b8ec22.json";
    private static final String INSTAGRAM_REELS_FIXTURE = "social-focus-instagram-1796732770928-78820196_reels.json";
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
    private final AtomicReference<Boolean> bottomComposer = new AtomicReference<>();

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

    public void testFacebookTallHomeVideoAllowsVerticalScrolling() throws Exception {
        loadFixture(SocialSite.FACEBOOK, FACEBOOK_TALL_VIDEO_FIXTURE);
        assertEquals("The snapshot contains an inline video post", "true", evaluate("""
                const player = document.querySelector('[data-testid="story-photo-0"] video');
                // Replay the live video's proportions independently of the sanitized layout.
                const height = innerHeight * 545 / 691;
                player.getBoundingClientRect = () => ({width: innerWidth, height, top: 0, bottom: height});
                player.getBoundingClientRect().bottom > 0
                """));
        assertVerticalScrollBlocked(false);

        evaluate("history.pushState(null, '', '/reel/_')");
        assertVerticalScrollBlocked(true);
    }

    public void testFacebookFixedCommentComposerKeepsNavigationButtonsPadded() throws Exception {
        loadFixture(SocialSite.FACEBOOK, FACEBOOK_COMMENTS_FIXTURE);
        matchCapturedViewport(FACEBOOK_COMMENTS_FIXTURE);
        awaitBottomComposer(true, "A fixed comment composer must keep the buttons padded");

        evaluate("""
                (() => {
                    const composer = document.querySelector('textarea').closest('[style*="position: fixed"]');
                    composer.style.transform = 'translateY(100%)';
                    document.body.appendChild(document.createElement('div'));
                })()
                """);
        SystemClock.sleep(500);
        assertEquals("A composer sliding away while scrolling must not release the padding",
                Boolean.TRUE, bottomComposer.get());


        evaluate("document.querySelector('textarea').closest('[style*=\"position: fixed\"]').remove()");
        awaitBottomComposer(false, "The padding must drop once the composer is gone");
    }

    public void testLinkedInAppShellCommentComposerKeepsNavigationButtonsPadded() throws Exception {
        loadFixture(SocialSite.LINKEDIN, LINKEDIN_COMMENTS_FIXTURE);
        // The capture drops LinkedIn's full-height column that keeps the composer at the bottom.
        evaluate("""
                (() => {
                    document.body.style.margin = '0';
                    Object.assign(document.querySelector('main').style,
                            {flexDirection: 'column', height: '100vh'});
                    Object.assign(document.querySelector('[style*="height: 543.333px"]').style,
                            {flex: '1 1 0', height: 'auto', minHeight: '0'});
                })()
                """);
        matchCapturedViewport(LINKEDIN_COMMENTS_FIXTURE);
        awaitBottomComposer(true, "A composer at the bottom of an app shell must keep the buttons padded");
    }

    public void testFacebookFeedDoesNotPadNavigationButtons() throws Exception {
        loadFixture(SocialSite.FACEBOOK, FACEBOOK_FIXTURE);
        SystemClock.sleep(500);
        assertEquals(Boolean.FALSE, bottomComposer.get());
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

    public void testFeedScrollLockSurvivesFilterReinjection() throws Exception {
        loadFixture(SocialSite.X, X_FIXTURE);
        String overflow = "getComputedStyle(document.documentElement).overflowY";
        String unlocked = evaluate(overflow);
        assertFalse("\"hidden\"".equals(unlocked));

        getInstrumentation().runOnMainSync(() -> browser.setScrollLocked(true));
        assertEquals("\"hidden\"", evaluate(overflow));
        evaluate("document.getElementById('focus-scroll-lock').remove()");
        setVideoHiding(true);
        assertEquals("\"hidden\"", evaluate(overflow));

        getInstrumentation().runOnMainSync(() -> browser.setScrollLocked(false));
        assertEquals(unlocked, evaluate(overflow));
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

    public void testInstagramHidesUseTheAppBanner() throws Exception {
        loadFixture(SocialSite.INSTAGRAM, "instagram-app-prompt.json");
        assertEquals("true", evaluate("""
                const banner = document.querySelector('main + div [style*="position: fixed"]');
                banner.querySelector('button') !== null && getComputedStyle(banner).display === 'none'
                """));
        assertEquals("true", evaluate("document.querySelector('nav header').getClientRects().length > 0"));
        assertEquals("true", evaluate("document.querySelector('a[href=\"/explore/\"]').getClientRects().length > 0"));
    }

    public void testInstagramRecognizesRemountedAppPromptByLabel() throws Exception {
        loadFixture(SocialSite.INSTAGRAM, INSTAGRAM_FIXTURE);
        evaluate("""
                const panel = document.createElement('aside');
                panel.style.position = 'sticky';
                panel.innerHTML = '<div><span><a role="link"></a></span></div><button aria-label="Close"></button>';
                document.body.prepend(panel);
                const action = panel.querySelector('a');
                """);
        evaluate("action.setAttribute('aria-label', 'Open in app')");
        assertEquals("true", evaluate("getComputedStyle(panel).display === 'none'"));
        evaluate("action.setAttribute('aria-label', 'Profile')");
        assertEquals("true", evaluate("panel.getClientRects().length > 0"));
        evaluate("""
                panel.querySelector('button').setAttribute('aria-label', 'Zamknij');
                action.textContent = 'Użyj aplikacji';
                """);
        assertEquals("true", evaluate("getComputedStyle(panel).display === 'none'"));
        evaluate("""
                action.textContent = '';
                action.setAttribute('aria-label', 'Użyj aplikacji');
                """);
        assertEquals("true", evaluate("getComputedStyle(panel).display === 'none'"));
        evaluate("""
                action.removeAttribute('aria-label');
                action.innerHTML = '<span>Use the app</span>';
                const home = document.createElement('a');
                home.textContent = 'Home';
                panel.append(home);
                """);
        assertEquals("true", evaluate("!action.getClientRects().length && home.getClientRects().length > 0"));
        evaluate("document.querySelector('article').append(action)");
        assertEquals("true", evaluate("action.getClientRects().length > 0"));
    }

    public void testInstagramFeedHeaderFollowsToolbarVisibility() throws Exception {
        loadFixture(SocialSite.INSTAGRAM, INSTAGRAM_FIXTURE);
        String headerVisible = "document.querySelector('nav header').getClientRects().length > 0";
        assertEquals("true", evaluate(headerVisible));
        getInstrumentation().runOnMainSync(() -> browser.setTopStatusInset(24));
        assertEquals("false", evaluate(headerVisible));
        assertEquals("true", evaluate("document.querySelector('a[href=\"/explore/\"]').getClientRects().length > 0"));
        getInstrumentation().runOnMainSync(() -> browser.setTopStatusInset(0));
        assertEquals("true", evaluate(headerVisible));
    }

    public void testInstagramHidesVideoPostsAndKeepsPhotoPostsVisible() throws Exception {
        JSONObject initial = loadFixture(SocialSite.INSTAGRAM, INSTAGRAM_FIXTURE);
        int videoPosts = initial.getInt("videoPosts");
        int ordinaryPosts = initial.getInt("ordinaryPosts");
        assertTrue("The fixture must include video posts", videoPosts > 0);
        assertTrue("The fixture must include photo posts", ordinaryPosts > 0);
        assertEquals("All video posts start visible", videoPosts, initial.getInt("visibleVideoPosts"));

        JSONObject hidden = setVideoHiding(true);
        assertEquals("Video hiding must hide the whole post", 0, hidden.getInt("visibleVideoPosts"));
        assertEquals("Photo posts stay visible", ordinaryPosts, hidden.getInt("visibleOrdinaryPosts"));

        JSONObject restored = setVideoHiding(false);
        assertEquals("Video posts return when hiding is off", videoPosts, restored.getInt("visibleVideoPosts"));
        assertEquals("Photo posts are still visible", ordinaryPosts, restored.getInt("visibleOrdinaryPosts"));
    }

    public void testInstagramKeepsCarouselsWhenVideoSlidesLoad() throws Exception {
        loadFixture(SocialSite.INSTAGRAM, INSTAGRAM_CAROUSEL_FIXTURE);
        String carouselState = """
                (() => {
                    const visible = element => element.getClientRects().length > 0
                            && getComputedStyle(element).visibility === 'visible';
                    const carousels = [...document.querySelectorAll('article')].filter(post => post.querySelector('li'));
                    return {
                        carousels: carousels.length,
                        visibleCarousels: carousels.filter(visible).length,
                        visibleVideos: [...document.querySelectorAll('article li video')].filter(visible).length
                    };
                })()
                """;
        setVideoHiding(true);
        evaluate("""
                const carousel = [...document.querySelectorAll('article')]
                        .filter(post => post.querySelector('li') && !post.querySelector('video')).pop();
                // Instagram adds a carousel's video slide once the user swipes near it.
                carousel.querySelector('li').appendChild(document.createElement('video'));
                """);
        JSONObject state = new JSONObject(evaluate(carouselState));
        assertTrue("The fixture must include carousels", state.getInt("carousels") > 1);
        assertEquals("Carousels stay in the feed", state.getInt("carousels"), state.getInt("visibleCarousels"));
        assertEquals("Video slides in carousels are hidden", 0, state.getInt("visibleVideos"));
    }

    public void testInstagramHiddenPostsKeepTheirSpaceInTheFeed() throws Exception {
        loadFixture(SocialSite.INSTAGRAM, INSTAGRAM_LONG_FEED_FIXTURE);
        String layout = """
                (() => [...document.querySelectorAll('article')].map(post => {
                    const box = post.getBoundingClientRect();
                    return Math.round(box.top + scrollY) + ':' + Math.round(box.height);
                }).join(','))()
                """;
        String shown = evaluate(layout);
        JSONObject hidden = setVideoHiding(true);
        assertTrue("The fixture must include hidden video posts", hidden.getInt("videoPosts") > 0);
        assertEquals("Video posts are hidden", 0, hidden.getInt("visibleVideoPosts"));
        // Instagram places posts by their expected height, so collapsing one would blank the feed.
        assertEquals("Hidden posts keep their position and height", shown, evaluate(layout));
    }

    public void testInstagramHidesExploreTabAndKeepsPostExploreLinks() throws Exception {
        loadFixture(SocialSite.INSTAGRAM, INSTAGRAM_FIXTURE);
        String searchState = """
                (() => {
                    const visible = element => element.getClientRects().length > 0;
                    const count = selector => [...document.querySelectorAll(selector)].filter(visible).length;
                    return {exploreTabs: count('a[href="/explore/"]'), postLinks: count('article a[href^="/explore/_"]')};
                })()
                """;
        JSONObject initial = new JSONObject(evaluate(searchState));
        assertEquals("The fixture must include the Explore tab", 1, initial.getInt("exploreTabs"));
        assertTrue("The fixture must include Explore links in posts", initial.getInt("postLinks") > 0);

        getInstrumentation().runOnMainSync(() -> {
            preferences.setBoolean("hideSearch", true);
            browser.injectFilters();
        });
        JSONObject hidden = new JSONObject(evaluate(searchState));
        assertEquals("The Explore tab is hidden", 0, hidden.getInt("exploreTabs"));
        assertEquals("Hashtag and location links in posts stay visible",
                initial.getInt("postLinks"), hidden.getInt("postLinks"));
    }

    public void testInstagramFeedVideoDoesNotBlockScrolling() throws Exception {
        loadFixture(SocialSite.INSTAGRAM, INSTAGRAM_FIXTURE);
        assertEquals("true", evaluate("""
                const player = document.querySelector('article video');
                player.getBoundingClientRect = () => ({
                    width: innerWidth, height: innerHeight * .8, top: 0, bottom: innerHeight * .8
                });
                player.getBoundingClientRect().bottom > 0
                """));
        assertVerticalScrollBlocked(false);
    }

    public void testInstagramReelsBlockVerticalScrolling() throws Exception {
        loadFixture(SocialSite.INSTAGRAM, INSTAGRAM_REELS_FIXTURE);
        assertVerticalScrollBlocked(true);
        getInstrumentation().runOnMainSync(() -> {
            preferences.setBoolean("blockVideoScroll", false);
            browser.injectFilters();
        });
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
                @Override public void onBottomComposerChanged(boolean pinned) { bottomComposer.set(pinned); }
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

    // Captured fixed elements keep pixel offsets that only line up in the original viewport.
    private void matchCapturedViewport(String fixture) throws Exception {
        JSONObject viewport = readFixture(getInstrumentation().getContext(), fixture).getJSONObject("viewport");
        int cssWidth = viewport.getInt("width");
        int cssHeight = viewport.getInt("height");
        float density = Float.parseFloat(evaluate("devicePixelRatio"));
        getInstrumentation().runOnMainSync(() ->
                page.layout(0, 0, Math.round(cssWidth * density), Math.round(cssHeight * density)));
        long deadline = SystemClock.uptimeMillis() + 5_000;
        while (!evaluate("innerHeight").equals(String.valueOf(cssHeight))) {
            if (SystemClock.uptimeMillis() > deadline) {
                throw new AssertionError("The WebView did not resize to the captured viewport");
            }
            SystemClock.sleep(50);
        }
    }

    private void awaitBottomComposer(boolean pinned, String message) {
        long deadline = SystemClock.uptimeMillis() + 3_000;
        while (!Boolean.valueOf(pinned).equals(bottomComposer.get()) && SystemClock.uptimeMillis() < deadline) {
            SystemClock.sleep(50);
        }
        assertEquals(message, Boolean.valueOf(pinned), bottomComposer.get());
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
