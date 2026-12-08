#!/usr/bin/env python3
"""Open a supported HTTPS page in Short Visit and retrieve its live WebView snapshot."""

import argparse
import base64
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile
from urllib.parse import urlsplit


ROOT = Path(__file__).resolve().parents[1]
APKS = ROOT / "app/build/outputs/apk"
RUNNER = "com.socialwrapper.focus.test/com.socialwrapper.focus.CapturePageRunner"
DOMAINS = {
    "x": ("x.com", "twitter.com"),
    "facebook": ("facebook.com", "fb.com"),
    "instagram": ("instagram.com",),
    "linkedin": ("linkedin.com",),
}


def capture(args):
    url = urlsplit(args.url)
    host = url.hostname or ""
    service = next((name for name, domains in DOMAINS.items()
                    if any(host == d or host.endswith("." + d) for d in domains)), None)
    if (not service or url.scheme != "https" or url.username is not None
            or url.port not in (None, 443) or any(c.isspace() for c in args.url)):
        raise ValueError("Supply an HTTPS page URL on X, Facebook, Instagram or LinkedIn.")
    if not 1 <= args.timeout <= 600:
        raise ValueError("--timeout must be between 1 and 600 seconds.")

    if args.build:
        subprocess.run([ROOT / "scripts/build-social-focus.sh", "assembleReleaseAndroidTest"],
                       check=True, stdout=sys.stderr)
    apks = [APKS / "release/app-release.apk", APKS / "androidTest/release/app-release-androidTest.apk"]
    if not all(apk.is_file() for apk in apks):
        raise ValueError("Missing APKs. Run this command with --build.")

    def adb(*command, **kwargs):
        process = subprocess.run(["docker", "exec", "-i", args.container, "adb", *command], **kwargs)
        if process.returncode:
            detail = process.stdout or process.stderr or ""
            if isinstance(detail, bytes):
                detail = detail.decode(errors="replace")
            raise RuntimeError(f"ADB {command[0]} failed ({process.returncode}). {detail.strip()}")
        return process

    if adb("shell", "getprop", "sys.boot_completed", capture_output=True,
           timeout=15).stdout.strip() != b"1":
        raise RuntimeError("The Android emulator has not finished booting.")
    for apk in apks:
        with apk.open("rb") as stream:
            # Stream directly to the package manager without a shared container-side file.
            result = adb("shell", "pm", "install", "-r", "-t", "-S", str(apk.stat().st_size),
                         stdin=stream, stdout=subprocess.PIPE, timeout=120)
            if result.stdout.strip() != b"Success":
                raise RuntimeError(result.stdout.decode(errors="replace"))

    request = json.dumps({"url": args.url, "selector": args.selector, "timeout": args.timeout})
    encoded = base64.urlsafe_b64encode(request.encode()).decode()
    result = adb("shell", "am", "instrument", "-w", "-e", "request", encoded, RUNNER,
                 stdout=subprocess.PIPE, text=True, timeout=args.timeout + 90).stdout
    filename = re.search(r"^INSTRUMENTATION_RESULT: snapshot=(short-visit-" + service
                         + r"-\d+-[a-f0-9]{8}\.json)$", result, re.M)
    if not filename or "INSTRUMENTATION_CODE: -1" not in result.splitlines():
        raise RuntimeError(result.strip() or "Capture runner returned no result.")
    name = filename.group(1)
    raw = adb("exec-out", "cat", "/sdcard/Download/" + name, stdout=subprocess.PIPE, timeout=30).stdout
    data = json.loads(raw)
    if (data.get("formatVersion") != 1 or data.get("service") != service
            or data.get("hostname", "").lower().removeprefix("www.") != host.removeprefix("www.")
            or not data.get("route", "").startswith("/") or not data.get("html", "").strip()):
        raise ValueError("Downloaded file does not describe the requested page.")

    args.output_dir.mkdir(parents=True, exist_ok=True)
    target = args.output_dir / name
    with tempfile.NamedTemporaryFile(dir=args.output_dir) as pending:
        pending.write(raw)
        pending.flush()
        os.link(pending.name, target)
    return target.resolve()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("url")
    parser.add_argument("--selector", default="body", help="Wait for this CSS selector in the live DOM.")
    parser.add_argument("--timeout", type=int, default=45, help="Page readiness timeout in seconds (default 45).")
    parser.add_argument("--build", action="store_true", help="Rebuild the release and test APKs before installing.")
    parser.add_argument("--container", default=os.environ.get("ANDROID17_CONTAINER_NAME", "social-focus-emulator-android17"))
    parser.add_argument("--output-dir", type=Path, default=ROOT / "snapshots")
    try:
        print(capture(parser.parse_args()))
    except (OSError, ValueError, RuntimeError, subprocess.SubprocessError) as error:
        sys.exit(f"Capture failed: {error}")


if __name__ == "__main__":
    main()
