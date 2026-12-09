package com.socialwrapper.focus;

import android.test.InstrumentationTestCase;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

@SuppressWarnings("deprecation")
public final class ReleaseUpdatesTest extends InstrumentationTestCase {
    public void testUpdateRequiresANewerVersion() throws JSONException {
        assertEquals("v0.8.10", ReleaseUpdates.findUpdate(release("v0.8.10", "uploaded"), "0.8.3"));
        assertNull(ReleaseUpdates.findUpdate(release("v0.8.3", "uploaded"), "0.8.3"));
        assertNull(ReleaseUpdates.findUpdate(release("v0.8.3", "uploaded"), "0.8.10"));
    }

    public void testReleaseRequiresShortVisitApk() throws JSONException {
        JSONArray assets = new JSONArray().put(asset("app-release.apk", "uploaded"));
        JSONObject release = new JSONObject().put("tag_name", "v0.8.3").put("assets", assets);
        try {
            ReleaseUpdates.findUpdate(release, "0.8.2");
            fail("Expected a release with only the old APK filename to fail the check");
        } catch (JSONException expected) {
            assertTrue(expected.getMessage().contains("short-visit.apk"));
        }

        assets.put(asset("short-visit.apk", "uploaded"));
        assertEquals("v0.8.3", ReleaseUpdates.findUpdate(release, "0.8.2"));
    }

    public void testDraftAndPrereleaseAreIgnored() throws JSONException {
        assertNull(ReleaseUpdates.findUpdate(release("v0.9.0", "uploaded").put("draft", true), "0.8.3"));
        assertNull(ReleaseUpdates.findUpdate(release("v0.9.0-beta.1", "uploaded").put("prerelease", true), "0.8.3"));
    }

    public void testIncompleteUploadDoesNotOfferADownload() throws JSONException {
        try {
            ReleaseUpdates.findUpdate(release("v0.9.0", "new"), "0.8.3");
            fail("Expected a release without a downloadable APK to fail the check");
        } catch (JSONException expected) {
            assertTrue(expected.getMessage().contains("short-visit.apk"));
        }
    }

    private static JSONObject release(String tag, String assetState) throws JSONException {
        return new JSONObject().put("tag_name", tag)
                .put("assets", new JSONArray().put(asset("short-visit.apk", assetState)));
    }

    private static JSONObject asset(String name, String state) throws JSONException {
        return new JSONObject().put("name", name).put("state", state);
    }
}
