#!/usr/bin/env python3
"""Check public BYBUS issue attachments without extracting, storing or logging them."""

import io
import json
import os
import re
import time
import urllib.error
import urllib.parse
import urllib.request
import zipfile
import zlib


LEGACY_THROUGH = 148  # Last existing report before the required upload.
MISSING = "缺少诊断包"
MAX_BYTES = 25 * 1024 * 1024
# Only GitHub file uploads, never arbitrary URLs from Markdown.
LINK = re.compile(
    r"https://github\.com/(?:user-attachments|gravere/BYBUS)/files/"
    r"[0-9]{1,20}/[\w.()+%~-]{1,512}\.zip(?=$|[\s)>\]\"'])", re.I)
BOT = "github-actions[bot]"


class Unavailable(Exception):
    """An outage or unknown response is not evidence of a missing report."""


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *args):
        return None


# Even the GitHub API client must never forward its bearer token on redirects.
OPEN = urllib.request.build_opener(NoRedirect()).open


def download(link):
    if not LINK.fullmatch(link):
        return b""
    # GitHub redirects attachments to signed storage. Never send a token here.
    for hop in range(2):
        try:
            with OPEN(link, timeout=10) as response:
                if response.status != 200:
                    raise Unavailable
                if response.headers.get_content_type() == 'text/html':
                    raise Unavailable
                return response.read(MAX_BYTES + 1)
        except urllib.error.HTTPError as error:
            if error.code in (404, 410):
                return b""
            if hop or error.code not in (301, 302, 303, 307, 308):
                raise Unavailable from None
            link = error.headers.get("Location", "")
            target = urllib.parse.urlsplit(link)
            if target.scheme != "https" or not re.fullmatch(
                    r"objects\.githubusercontent\.com|"
                    r"github-production-user-asset-\d+\.s3\.amazonaws\.com",
                    target.netloc):
                raise Unavailable from None
        except OSError:
            raise Unavailable from None
    raise Unavailable


def is_report(data):
    # Both the 1.0 and 1.2 exporters place these files at the ZIP root.
    if len(data) > MAX_BYTES or not data.startswith(b"PK\x03\x04"):
        return False
    try:
        with zipfile.ZipFile(io.BytesIO(data)) as archive:
            names = archive.namelist()
            if len(names) > 4096 or any(names.count(n) != 1 for n in
                                        ("README.txt", "runtime.txt", "logcat.txt")):
                return False
            info = archive.getinfo("runtime.txt")
            if (info.compress_type not in (zipfile.ZIP_STORED, zipfile.ZIP_DEFLATED)
                    or info.file_size > 1024 * 1024 or info.flag_bits & 1):
                return False
            with archive.open(info) as runtime:
                head = runtime.read(8192).splitlines()
            return (b"package=io.github.gravere.bybus" in head
                    and any(re.fullmatch(rb"appVersionCode=[0-9]+", line) for line in head))
    except (zipfile.BadZipFile, EOFError, ValueError, RuntimeError, OSError, zlib.error):
        return False


def has_report(body, fetch=download):
    links = list(dict.fromkeys(LINK.findall(body or "")))
    uncertain = False
    for url in links[:4]:
        for attempt in range(2):
            try:
                if is_report(fetch(url)):
                    return True
                break
            except Unavailable:
                if attempt:
                    uncertain = True
                else:
                    time.sleep(2)
    if uncertain:
        raise Unavailable
    return False


def labels(issue):
    return {item["name"].casefold() for item in issue["labels"]}


def process(event, api, validate=has_report):
    action = event["action"]
    if action == "labeled" and event["label"]["name"].casefold() != "bug":
        return
    number = int(event["issue"]["number"])
    path = f"/issues/{number}"
    issue = api(path)
    current = labels(issue)
    marked = MISSING in current
    if "pull_request" in issue or "bug" not in current:
        return
    # Do not retroactively close existing reports for a title/body correction.
    if action == "edited":
        if number <= LEGACY_THROUGH and not marked:
            return
        if "body" not in event.get("changes", {}):
            return
    if issue["state"] == "closed" and not (marked and
            (issue.get("closed_by") or {}).get("login") == BOT):
        return
    valid = validate(issue.get("body"))
    if valid and not marked:
        return
    # Re-check after the download. An edited issue gets its own queued run.
    latest = api(path)
    if any(latest.get(key) != issue.get(key) for key in ("body", "state", "closed_by")) or labels(latest) != current:
        return
    if valid:
        if issue["state"] == "closed":
            api(path, "PATCH", {"state": "open", "state_reason": "reopened"})
        api(path + "/labels/" + urllib.parse.quote(MISSING), "DELETE")
    elif issue["state"] == "open":
        if not marked:
            api(path + "/labels", "POST", {"labels": [MISSING]})
        api(path, "PATCH", {"state": "closed", "state_reason": "not_planned"})


def api(path, method="GET", payload=None):
    url = "https://api.github.com/repos/" + os.environ["GITHUB_REPOSITORY"] + path
    request = urllib.request.Request(url, method=method, headers={
        "Accept": "application/vnd.github+json",
        "Authorization": "Bearer " + os.environ["GITHUB_TOKEN"],
        "Content-Type": "application/json",
    }, data=json.dumps(payload).encode() if payload is not None else None)
    with OPEN(request, timeout=12) as response:
        return json.loads(response.read() or b"null")


if __name__ == "__main__":
    try:
        with open(os.environ["GITHUB_EVENT_PATH"], encoding="utf-8") as stream:
            process(json.load(stream), api)
    except Exception:
        # No response bodies, private signed URLs or attachment contents in CI.
        raise SystemExit("Could not verify the report or update the issue. Retry this run.") from None
