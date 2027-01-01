#!/usr/bin/env python3
"""Verify and package Android outputs; never sign, read passwords, or infer release from a filename."""
from __future__ import annotations

import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import zipfile

ROOT = Path(__file__).resolve().parents[1]
APPLICATION_ID = "app.webrpi.shell"
# Exactly the permissions the Android shell is allowed to request, in the
# order the manifest declares them, which is the order aapt prints. Anything
# else in the built APK is a change nobody asked for.
# INTERNET: the WebView and the session watcher.
# RECORD_AUDIO: WebView voice dictation on a trusted page (runtime prompt).
# MODIFY_AUDIO_SETTINGS: WebView/WebRTC audio mode and routing for getUserMedia
# (install-time normal permission; missing it causes NotReadableError).
# POST_NOTIFICATIONS: reporting finished and interrupted sessions in the
# notification shade.
# FOREGROUND_SERVICE plus the SPECIAL_USE, CONNECTED_DEVICE, MEDIA_PLAYBACK
# and REMOTE_MESSAGING types: the session watcher runs as a foreground service,
# because the system otherwise freezes it with the app once the screen goes
# off. specialUse is the catch-all with no background time limit (unlike
# dataSync, which stops after 6 h on Android 15+); connectedDevice needs only
# the Wi-Fi permissions already declared; mediaPlayback may map to the HarmonyOS audioPlayback continuous task
# in the Droitong container; remoteMessaging is a runtime fallback for
# containers or Android 14 devices that reject the other combination.
# WAKE_LOCK: keeps the CPU awake between the live stream's 15 s keep-alives.
# ACCESS_WIFI_STATE and CHANGE_WIFI_STATE: keep Wi-Fi from dropping into
# power-save once the screen goes off.
# RECEIVE_BOOT_COMPLETED: restarts the watch after a reboot or an app update.
# REQUEST_IGNORE_BATTERY_OPTIMIZATIONS: lets the settings sheet ask for the
# battery-optimization exemption through the system dialog.
# WRITE_EXTERNAL_STORAGE (maxSdkVersion 28): copying an exported download to
# shared public Downloads on Android 8-9 needs this runtime permission; Q+
# uses MediaStore.Downloads without it. aapt also prints the matching
# READ_EXTERNAL_STORAGE maxSdkVersion='28' line beside it.
PERMISSIONS = [
    "android.permission.INTERNET",
    "android.permission.RECORD_AUDIO",
    "android.permission.MODIFY_AUDIO_SETTINGS",
    "android.permission.POST_NOTIFICATIONS",
    "android.permission.FOREGROUND_SERVICE",
    "android.permission.FOREGROUND_SERVICE_SPECIAL_USE",
    "android.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE",
    "android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK",
    "android.permission.FOREGROUND_SERVICE_REMOTE_MESSAGING",
    "android.permission.WAKE_LOCK",
    "android.permission.ACCESS_WIFI_STATE",
    "android.permission.CHANGE_WIFI_STATE",
    "android.permission.RECEIVE_BOOT_COMPLETED",
    "android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS",
    "android.permission.WRITE_EXTERNAL_STORAGE",
]
# Permissions whose badging entry carries an explicit maxSdkVersion. aapt
# prints them as `uses-permission: name='...' maxSdkVersion='N'` and adds
# READ_EXTERNAL_STORAGE beside WRITE_EXTERNAL_STORAGE with the same cap.
MAX_SDK_PERMISSIONS = {
    "android.permission.WRITE_EXTERNAL_STORAGE": 28,
}
# Some engineered device images auto-add these beside a maxSdkVersion-scoped
# permission; accept only that exact scoped form, in the position aapt prints.
AUTO_ADDED_PERMISSIONS = {
    "android.permission.READ_PHONE_STATE": "",
    "android.permission.READ_EXTERNAL_STORAGE": "28",
}


def version(root: Path = ROOT) -> tuple[str, int]:
    values = dict(line.split("=", 1) for line in (root / "version.properties").read_text().splitlines() if "=" in line)
    name, code = values["versionName"], int(values["versionCode"])
    if not re.fullmatch(r"\d+\.\d+\.\d+", name) or not 1 <= code <= 2100000000:
        raise ValueError("Invalid Android version.properties")
    return name, code


def check_tag(tag: str, name: str) -> None:
    if tag != f"webrpi-v{name}":
        raise ValueError("Android tag must exactly match version.properties")


def check_badging(text: str, variant: str, name: str, code: int) -> None:
    match = re.search(r"^package: name='([^']+)' versionCode='(\d+)' versionName='([^']+)'", text, re.M)
    if not match or match.groups() != (APPLICATION_ID, str(code), name):
        raise ValueError("APK application identity or version mismatch")
    if not re.search(r"^sdkVersion:'26'$", text, re.M) or not re.search(r"^targetSdkVersion:'35'$", text, re.M):
        raise ValueError("Unexpected Android SDK contract")
    # Exact declaration form, including maxSdkVersion where the manifest
    # scopes a permission to old Android releases. An APK that declares
    # anything else, or scopes a permission to an SDK range with
    # uses-permission-sdk-N (silently absent below that API level), is rejected.
    declared = re.findall(r"^uses-permission: name='([^']+)'(?: maxSdkVersion='(\d+)')?$", text, re.M)
    allowed = dict(MAX_SDK_PERMISSIONS)
    allowed.update(AUTO_ADDED_PERMISSIONS)
    # aapt always prints auto-added permissions immediately after the
    # declaration that caused them; enforce that instead of accepting them
    # in arbitrary positions.
    expected = []
    for name in PERMISSIONS:
        cap = MAX_SDK_PERMISSIONS.get(name)
        expected.append((name, str(cap) if cap else ""))
        if name == "android.permission.WRITE_EXTERNAL_STORAGE":
            for auto, auto_cap in AUTO_ADDED_PERMISSIONS.items():
                expected.append((auto, auto_cap))
    if declared != expected or re.search(r"^uses-permission-sdk-\d+:", text, re.M):
        raise ValueError("Unexpected APK permissions")
    debuggable = bool(re.search(r"^application-debuggable$", text, re.M))
    if debuggable != (variant == "debug"):
        raise ValueError("APK debuggable flag does not match requested variant")


def check_signature(returncode: int, text: str, variant: str, expected: str | None) -> str | None:
    if variant == "unsigned-release":
        if returncode == 0 or not re.search(r"Missing META-INF/MANIFEST.MF|no.*signatures|not signed", text, re.I):
            raise ValueError("Unsigned verification requires an actually unsigned APK")
        return None
    if returncode != 0:
        raise ValueError("APK signature verification failed")
    certs = re.findall(r"Signer #\d+ certificate SHA-256 digest: ([a-fA-F0-9]{64})", text)
    if len(certs) != 1:
        raise ValueError("Exactly one verified signing certificate is required")
    cert = certs[0].lower()
    if variant == "release":
        if not expected or not re.fullmatch(r"[a-fA-F0-9]{64}", expected):
            raise ValueError("Release packaging requires a trusted expected certificate SHA-256")
        if cert != expected.lower() or "CN=Android Debug" in text:
            raise ValueError("Release signer does not match the fixed release certificate")
    return cert


def tool(sdk: Path, name: str) -> Path:
    suffix = ".bat" if os.name == "nt" and name == "apksigner" else ".exe" if os.name == "nt" else ""
    result = sdk / "build-tools/35.0.0" / (name + suffix)
    if not result.is_file():
        raise ValueError(f"Missing Android build-tools 35.0.0 tool: {name}")
    return result


def run(command: list[str]) -> subprocess.CompletedProcess:
    return subprocess.run(command, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, encoding="utf-8", errors="replace", check=False)


def source_info() -> dict:
    result = run(["git", "-C", str(ROOT), "rev-parse", "HEAD"])
    commit = result.stdout.strip()
    if result.returncode or not re.fullmatch(r"[a-f0-9]{40,64}", commit):
        raise ValueError("Build must run from a Git checkout with an exact source commit")
    status = run(["git", "-C", str(ROOT), "status", "--porcelain", "--untracked-files=normal", "--", "."])
    if status.returncode:
        raise ValueError("Cannot determine source tree state")
    return {"commit": commit, "dirty": bool(status.stdout.strip())}


def package(variant: str, output: Path, sdk: Path, expected: str | None) -> Path:
    name, code = version()
    build_variant = "debug" if variant == "debug" else "release"
    build = ROOT / f"app/build/outputs/apk/{build_variant}"
    metadata = json.loads((build / "output-metadata.json").read_text())
    elements = metadata.get("elements", [])
    if metadata.get("applicationId") != APPLICATION_ID or metadata.get("variantName") != build_variant or len(elements) != 1:
        raise ValueError("Unexpected APK output metadata")
    element = elements[0]
    if element.get("versionName") != name or element.get("versionCode") != code:
        raise ValueError("Stale build version; rebuild before packaging")
    apk = (build / element["outputFile"]).resolve()
    if apk.parent != build.resolve() or not apk.is_file() or not zipfile.is_zipfile(apk):
        raise ValueError("APK output must be a regular ZIP file within the build directory")
    badging = run([str(tool(sdk, "aapt")), "dump", "badging", str(apk)])
    if badging.returncode:
        raise ValueError("Cannot inspect APK manifest")
    check_badging(badging.stdout, variant, name, code)
    signature = run([str(tool(sdk, "apksigner")), "verify", "--verbose", "--print-certs", str(apk)])
    cert = check_signature(signature.returncode, signature.stdout, variant, expected)
    source = source_info()
    output.mkdir(parents=True, exist_ok=True)
    target = output / f"webrpi-{name}-{variant}.apk"
    shutil.copyfile(apk, target)
    digest = hashlib.sha256(target.read_bytes()).hexdigest()
    # Write bytes so Windows cannot translate LF into a filename-breaking CRLF
    # when a Linux user runs sha256sum -c on the downloaded checksum.
    target.with_suffix(".apk.sha256").write_bytes(f"{digest}  {target.name}\n".encode("ascii"))
    report = {"applicationId": APPLICATION_ID, "versionName": name, "versionCode": code,
              "variant": variant, "installable": cert is not None, "debuggable": variant == "debug",
              "minSdk": 26, "targetSdk": 35, "permissions": list(PERMISSIONS),
              "source": source, "certificateSha256": cert, "sha256": digest, "bytes": target.stat().st_size,
              "originConfiguration": "build-environment", "client": "online-system-webview"}
    target.with_suffix(".json").write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
    print(f"Packaged {target.name}: {digest}")
    return target


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="command", required=True)
    ver = sub.add_parser("version")
    ver.add_argument("--tag")
    pack = sub.add_parser("package")
    pack.add_argument("--variant", choices=["debug", "release", "unsigned-release"], required=True)
    pack.add_argument("--output", type=Path, default=ROOT / "dist")
    pack.add_argument("--sdk", type=Path, default=None)
    args = parser.parse_args()
    if args.command == "version":
        name, _ = version()
        if args.tag:
            check_tag(args.tag, name)
        print(name)
    else:
        sdk = args.sdk or Path(os.environ.get("ANDROID_SDK_ROOT") or os.environ.get("ANDROID_HOME") or Path.home() / "Android/Sdk")
        package(args.variant, args.output.resolve(), sdk, os.environ.get("RPI_WEB_ANDROID_CERT_SHA256"))


if __name__ == "__main__":
    try:
        main()
    except (ValueError, OSError, KeyError, json.JSONDecodeError) as error:
        print(f"Android packaging failed: {error}", file=sys.stderr)
        sys.exit(1)
