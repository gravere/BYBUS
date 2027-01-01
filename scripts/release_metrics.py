"""Per-build release badges and a durable upload-ID ledger for retired assets."""
import base64
import csv
import datetime as dt
import io
import json
import re
import urllib.parse
import urllib.request

REPO = "gravere/BYBUS"
BRANCH = "release-counts"
FILE = "downloads.csv"
TAG = re.compile(r"v[0-9]+(?:\.[0-9]+){1,2}-build\.[0-9]+")
FILES = (("BYBUS-Android.apk", "APK 下载", "40665C"),
         ("bybus-app-update.json", "终端更新请求", "536E81"))
HEADER = ["tag", "asset_id", "file", "download_count", "observed_utc"]
BEGIN = "<!-- bybus:counts -->"
END = "<!-- /bybus:counts -->"


def check(ok, reason):
    if not ok:
        raise ValueError(reason)


def badges(tag):
    check(TAG.fullmatch(tag), "Invalid release tag")
    links = []
    for filename, label, color in FILES:
        # An explicit .svg also prevents the manifest's .json being interpreted
        # as the Shields response format. Never aggregate the entire release.
        url = (f"https://img.shields.io/github/downloads/{REPO}/{tag}/{filename}.svg"
               f"?displayAssetName=false&style=flat&label={urllib.parse.quote(label)}"
               f"&labelColor=59636E&color={color}")
        links.append(f"![{label}]({url})")
    return BEGIN + "\n" + " ".join(links) + "\n" + END


def decorate(body, tag):
    body = body or ""
    section = badges(tag)
    if BEGIN not in body and END not in body:
        return body + ("\n\n" if body else "") + section
    check(body.count(BEGIN) == body.count(END) == 1 and body.index(BEGIN) < body.index(END),
          "Ambiguous download badges; leave the release body untouched")
    return body[:body.index(BEGIN)] + section + body[body.index(END) + len(END):]


def snapshot(release, now):
    tag = release["tag_name"]
    check(TAG.fullmatch(tag) and release.get("draft") is False and release.get("prerelease") is False
          and release.get("published_at"), "Not a published stable release")
    rows = []
    for name, _, _ in FILES:
        matches = [a for a in release["assets"] if a["name"] == name]
        check(len(matches) == 1, f"{tag}: expected one {name}")
        asset = matches[0]
        check(asset.get("state") == "uploaded" and asset.get("browser_download_url") ==
              f"https://github.com/{REPO}/releases/download/{tag}/{name}", "Unexpected asset")
        check(type(asset.get("id")) is int and asset["id"] > 0 and
              type(asset.get("download_count")) is int and asset["download_count"] >= 0,
              "No trustworthy asset count")
        rows.append([tag, str(asset["id"]), name, str(asset["download_count"]), now])
    check(rows[0][1] != rows[1][1], "Duplicate asset IDs")
    return rows


def merged(previous, entries):
    # Download counts are cumulative counters. A repeat snapshot must never add
    # another copy, and a replacement upload has an independent immutable ID.
    data = csv.reader(io.StringIO(previous))
    check(next(data, None) == HEADER, "Unexpected ledger format")
    by_id = {}
    for row in [*data, *entries]:
        check(len(row) == len(HEADER), "Truncated ledger")
        tag, ident, name, count, at = row
        check(TAG.fullmatch(tag) and re.fullmatch(r"[1-9][0-9]*", ident)
              and name in (FILES[0][0], FILES[1][0]) and re.fullmatch(r"[0-9]+", count)
              and re.fullmatch(r"[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}Z", at),
              "Invalid download record")
        old = by_id.get(ident)
        check(not old or row[:3] == old[:3], "Asset identity changed")
        if not old or int(count) > int(old[3]):
            by_id[ident] = row
    output = io.StringIO()
    writer = csv.writer(output, lineterminator="\n")
    writer.writerow(HEADER)
    writer.writerows(sorted(by_id.values(), key=lambda r: (-int(r[0].split(".")[-1]), int(r[1]))))
    return output.getvalue()


def snapshot_before_cleanup(api, releases):
    when = dt.datetime.now(dt.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    rows = [entry for release in releases for entry in snapshot(release, when)]
    path = f"contents/{FILE}"
    current = api(f"{path}?ref={BRANCH}")
    check(current["encoding"] == "base64" and current.get("type") == "file", "Missing ledger file")
    before = base64.b64decode(current["content"]).decode("utf-8")
    after = merged(before, rows)
    if before == after:
        return
    update = api(path, "PUT", dict(branch=BRANCH, sha=current["sha"],
        message="Record BYBUS release counts", content=base64.b64encode(after.encode()).decode()))
    # A stale branch or failed write must never be followed by a release deletion.
    revision = update["commit"]["sha"]
    check(re.fullmatch(r"[0-9a-f]{40}", revision), "Missing snapshot revision")
    stored = api(f"{path}?ref={revision}")
    check(base64.b64decode(stored["content"]).decode("utf-8") == after, "Ledger readback failed")


def refresh_badges(api, retained):
    for item in retained:
        path = f"releases/{item['id']}"
        current = api(path)
        check(current["id"] == item["id"] and current["tag_name"] == item["tag_name"],
              "Release changed before badge update")
        snapshot(current, "unused")
        new = decorate(current.get("body"), current["tag_name"])
        if new == current.get("body"):
            continue
        result = api(path, "PATCH", {"body": new})
        check(result["id"] == item["id"] and result["body"] == new, "Failed to update release badges")


def github(token):
    """Only the fixed ledger file and release body can be changed here."""
    def api(path, method="GET", data=None):
        ledger = f"contents/{FILE}"
        read_ledger = re.fullmatch(re.escape(ledger) + r"\?ref=(?:release-counts|[0-9a-f]{40})", path)
        release = re.fullmatch(r"releases/[1-9][0-9]*", path)
        check((method == "GET" and (read_ledger or release) and data is None)
              or (method == "PUT" and path == ledger and data.get("branch") == BRANCH
                  and set(data) == {"branch", "sha", "message", "content"})
              or (method == "PATCH" and release and set(data) == {"body"}), "Invalid release metadata operation")
        request = urllib.request.Request(f"https://api.github.com/repos/{REPO}/{path}", method=method,
            data=json.dumps(data).encode() if data else None,
            headers={"Authorization": "Bearer " + token, "Accept": "application/vnd.github+json",
                     "Content-Type": "application/json", "User-Agent": "BYBUS-ReleaseMetrics",
                     "Cache-Control": "no-cache", "X-GitHub-Api-Version": "2022-11-28"})
        with urllib.request.urlopen(request, timeout=25) as response:
            return json.load(response)
    return api
