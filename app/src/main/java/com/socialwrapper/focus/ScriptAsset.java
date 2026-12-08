package com.socialwrapper.focus;

import android.content.Context;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

final class ScriptAsset {
    private ScriptAsset() {}

    static String read(Context context, String name) throws IOException {
        try (InputStreamReader input = new InputStreamReader(
                context.getAssets().open(name), StandardCharsets.UTF_8)) {
            StringBuilder contents = new StringBuilder();
            char[] buffer = new char[4096];
            int count;
            while ((count = input.read(buffer)) != -1) contents.append(buffer, 0, count);
            return contents.toString();
        }
    }
}
