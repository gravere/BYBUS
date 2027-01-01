#!/usr/bin/env python3
"""Keep three current stable releases plus the final 1.0; never delete tags."""
import argparse
import hashlib
import json
import os
import re
import urllib.request

import release_metrics

REPO = "gravere/BYBUS"
BASE = f"/repos/{REPO}"
TAG = re.compile(r"(v(\d+)\.(\d+)\.(\d+))-build\.(\d+)")
PROTECTED_TAG = "v1.0.151-build.207"
FILES = ("BYBUS-Android.apk", "bybus-app-update.json", "SHA256SUMS.txt")


def require(condition, message):
    if not condition:
        raise RuntimeError(message)


def stable_releases(releases):
    result = [r for r in releases if TAG.fullmatch(r.get("tag_name", ""))
              and r.get("draft") is False and r.get("prerelease") is False
              and r.get("published_at")]
    require(len({r["id"] for r in result}) == len(result), "Duplicate release IDs")
    require(len({r["tag_name"] for r in result}) == len(result), "Duplicate release tags")
    require(len({int(TAG.fullmatch(r["tag_name"])[5]) for r in result}) == len(result),
            "Duplicate stable build numbers")
    return sorted(result, key=lambda r: int(TAG.fullmatch(r["tag_name"])[5]), reverse=True)


def retention_plan(releases):
    protected = [r for r in releases if r["tag_name"] == PROTECTED_TAG]
    require(len(protected) == 1, "Final 1.0 release is missing; refusing cleanup")
    current = [r for r in releases if tuple(map(int, TAG.fullmatch(r["tag_name"]).groups()[1:4])) >= (1, 1, 0)]
    require(current, "Publish and verify 1.1 before retiring older 1.0 releases")
    keep_ids = {r["id"] for r in current[:3] + protected}
    return ([r for r in releases if r["id"] in keep_ids],
            [r for r in releases if r["id"] not in keep_ids])


def list_releases(api):
    releases = []
    for page in range(1, 21):
        batch = api(f"{BASE}/releases?per_page=100&page={page}")
        require(isinstance(batch, list), "Invalid release list")
        releases.extend(batch)
        if len(batch) < 100:
            return stable_releases(releases)
    raise RuntimeError("Release pagination incomplete; refusing cleanup")


def verify_release(release, read_url):
    tag = release["tag_name"]
    required = {}
    for name in FILES:
        matches = [a for a in release["assets"] if a["name"] == name]
        require(len(matches) == 1, f"{tag}: missing or duplicate {name}")
        asset = required[name] = matches[0]
        require(asset.get("state") == "uploaded" and asset.get("size", 0) > 0,
                f"{tag}: incomplete {name}")
        require(re.fullmatch(r"sha256:[0-9a-f]{64}", asset.get("digest") or ""),
                f"{tag}: missing digest for {name}")
        require(asset["browser_download_url"] ==
                f"https://github.com/{REPO}/releases/download/{tag}/{name}", "Unexpected asset URL")

    def small_file(name, limit):
        asset = required[name]
        status, _, data = read_url(asset["browser_download_url"], limit)
        require(status == 200 and len(data) == asset["size"] and len(data) <= limit,
                f"{tag}: cannot download complete {name}")
        require("sha256:" + hashlib.sha256(data).hexdigest() == asset["digest"],
                f"{tag}: {name} digest mismatch")
        return data

    raw = small_file("bybus-app-update.json", 256 * 1024)
    manifest = json.loads(raw)
    match = TAG.fullmatch(tag)
    version, code = match[1], match[5]
    apk = required["BYBUS-Android.apk"]
    require(manifest.get("packageName") == "io.github.gravere.bybus"
            and manifest.get("versionName") == version
            and manifest.get("versionCode") == int(code)
            and manifest.get("apkName") == apk["name"]
            and manifest.get("size") == apk["size"]
            and "sha256:" + manifest.get("sha256", "") == apk["digest"],
            f"{tag}: manifest does not describe this APK")
    checksums = small_file("SHA256SUMS.txt", 64 * 1024).decode("utf-8").splitlines()
    for name in FILES[:2]:
        require(required[name]["digest"][7:] + "  " + name in checksums,
                f"{tag}: checksum missing for {name}")
    status, headers, prefix = read_url(apk["browser_download_url"], 256, {"Range": "bytes=0-255"})
    require(status == 206 and len(prefix) == 256 and prefix.startswith(b"PK")
            and headers.get("Content-Range") == f"bytes 0-255/{apk['size']}",
            f"{tag}: APK download unavailable")


def prune(api, read_url, apply=False, metrics=None):
    releases = list_releases(api)
    keep, old = retention_plan(releases)
    report = dict(protected=PROTECTED_TAG, keep=[r["tag_name"] for r in keep],
                  remove=[r["tag_name"] for r in old], deleted=[])
    if not old:
        if apply and metrics is not None:
            release_metrics.snapshot_before_cleanup(metrics, releases)
            release_metrics.refresh_badges(metrics, keep)
        return report
    require(api(f"{BASE}/releases/latest")["id"] == keep[0]["id"], "Latest release is not the newest stable build")
    # The archived 1.0 is verified too, but never consumes a current-release slot.
    for release in keep:
        verify_release(release, read_url)
    if apply:
        identity = lambda rows: [(r["id"], r["tag_name"]) for r in rows]
        refreshed = list_releases(api)
        require(identity(refreshed) == identity(releases), "Releases changed during validation; retry")
        assets = lambda rows: [[(a["name"], a.get("state"), a.get("size"), a.get("digest"),
                                a.get("browser_download_url")) for a in r["assets"]] for r in rows]
        require(assets(retention_plan(refreshed)[0]) == assets(keep), "Retained assets changed during validation; retry")
        if metrics is not None:
            release_metrics.snapshot_before_cleanup(metrics, refreshed)
            release_metrics.refresh_badges(metrics, keep)
        for release in old:
            path = f"{BASE}/releases/{release['id']}"
            current = api(path)
            require(current["tag_name"] != PROTECTED_TAG and
                    current["tag_name"] == release["tag_name"] and stable_releases([current]),
                    "Release changed before deletion")
            if metrics is not None:
                require(current["id"] == release["id"], "Release ID changed before deletion")
                release_metrics.snapshot_before_cleanup(metrics, [current])
            api(path, "DELETE")
            report["deleted"].append(release["tag_name"])
            print("Removed release assets: " + release["tag_name"], flush=True)
        require(identity(list_releases(api)) == identity(keep), "Final release list changed; inspect before retrying")
    return report


def read_public(url, limit, headers=None):
    request = urllib.request.Request(url, headers={"User-Agent": "BYBUS-ReleaseRetention",
        "Cache-Control": "no-cache", **(headers or {})})
    with urllib.request.urlopen(request, timeout=30) as response:
        return response.status, response.headers, response.read(limit + 1)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apply", action="store_true", help="Delete verified obsolete release objects and attachments")
    args = parser.parse_args()
    require(os.environ.get("GITHUB_REPOSITORY") == REPO, "Only the public BYBUS repository is supported")
    token = os.environ["GITHUB_TOKEN"]

    def api(path, method="GET"):
        require(path.startswith(BASE + "/releases"), "Only release endpoints are allowed")
        require(method == "GET" or (method == "DELETE" and
                re.fullmatch(re.escape(BASE) + r"/releases/\d+", path)), "Invalid release operation")
        request = urllib.request.Request("https://api.github.com" + path, method=method, headers={
            "Authorization": "Bearer " + token, "Accept": "application/vnd.github+json",
            "X-GitHub-Api-Version": "2022-11-28", "User-Agent": "BYBUS-ReleaseRetention"})
        with urllib.request.urlopen(request, timeout=30) as response:
            data = response.read(4 * 1024 * 1024 + 1)
            require(len(data) <= 4 * 1024 * 1024, "Release response too large")
            return json.loads(data) if data else None

    metrics = release_metrics.github(token) if args.apply else None
    print(json.dumps(prune(api, read_public, args.apply, metrics), indent=2))


if __name__ == "__main__":
    main()
