---
name: capture-short-visit-page
description: Capture a live X, Facebook, Instagram, or LinkedIn page in the Short Visit Android emulator and retrieve its sanitized WebView JSON for debugging or fixture replay.
---

Run the project helper from the Short Visit checkout. Supply the requested HTTPS URL. When the bug depends on a specific element, use a CSS selector that identifies it on the live page. For example, to capture an Instagram feed after a video loads, run

```sh
./scripts/capture-social-focus.py --build 'https://www.instagram.com/' --selector 'article video'
```

Use `--build` on first use and after app or instrumentation changes. For repeated captures with the same APKs, omit it. The script updates both APKs in the running persistent emulator, opens the URL in Short Visit, and prints the local snapshot path. If the container is stopped, start the existing container. For a first-time emulator, use the repository's build and start scripts.

On timeout, inspect the emulator at the noVNC address from the startup script. A sign-in redirect, daily usage limit, or missing selector needs attention before repeating the capture. If authentication is needed, have the user sign in inside Short Visit. Use the final canonical URL if the site redirects the requested path.

Inspect the returned JSON's service, route and HTML for the structure involved in the bug. Report the file path and what it contains. The route masks IDs and the capture strips page scripts and post text. For an offline regression, copy the relevant file into `app/src/androidTest/assets/` and reference it from the test that exercises the behavior.
