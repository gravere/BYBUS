import copy
import base64
import csv
import io
import release_metrics as metrics
import hashlib
import importlib.util
import json
from pathlib import Path
import unittest

spec = importlib.util.spec_from_file_location("retention", Path(__file__).with_name("prune-releases.py"))
retention = importlib.util.module_from_spec(spec)
spec.loader.exec_module(retention)


class RetentionTest(unittest.TestCase):
    def setUp(self):
        self.urls = {}
        self.rows = [self.release(n) for n in (149, 150, 151, 255, 256, 257, 258)]
        self.calls = []

    def release(self, number):
        version = f"v1.0.{number}" if number < 255 else f"v1.1.{number - 255}"
        code = number + 56 if number < 255 else number
        tag = f"{version}-build.{code}"
        manifest = dict(packageName="io.github.gravere.bybus", versionName=version,
            versionCode=code, apkName="BYBUS-Android.apk", size=4096, sha256="a" * 64)
        raw = json.dumps(manifest).encode()
        sums = ("a" * 64 + "  BYBUS-Android.apk\n" + hashlib.sha256(raw).hexdigest() +
                "  bybus-app-update.json\n").encode()
        assets = []
        for name, data in zip(retention.FILES, (b"PK" + b"x" * 254, raw, sums)):
            url = f"https://github.com/{retention.REPO}/releases/download/{tag}/{name}"
            self.urls[url] = data
            assets.append(dict(name=name, size=4096 if name.endswith(".apk") else len(data),
                state="uploaded", digest="sha256:" + ("a" * 64 if name.endswith(".apk")
                else hashlib.sha256(data).hexdigest()), browser_download_url=url))
        return dict(id=number, tag_name=tag, draft=False, prerelease=False,
                    published_at="2026-12-03T00:00:00Z", assets=assets)

    def api(self, path, method="GET"):
        self.calls.append((path, method))
        if "?per_page=100&page=" in path:
            page = int(path.split("page=")[-1])
            return copy.deepcopy(self.rows[(page - 1) * 100:page * 100])
        if path.endswith("/latest"):
            return copy.deepcopy(retention.stable_releases(self.rows)[0])
        key = int(path.rsplit("/", 1)[1])
        row = next(r for r in self.rows if r["id"] == key)
        if method == "DELETE":
            self.rows.remove(row)
            return None
        return copy.deepcopy(row)

    def read_url(self, url, limit, headers=None):
        data = self.urls[url]
        if headers:
            self.assertEqual(headers, {"Range": "bytes=0-255"})
            return 206, {"Content-Range": "bytes 0-255/4096"}, data
        return 200, {}, data

    def assert_no_delete(self):
        self.assertFalse(any(method == "DELETE" for _, method in self.calls))

    def test_apply_keeps_three_numeric_builds_and_deletes_only_old_release_object(self):
        result = retention.prune(self.api, self.read_url, apply=True)
        self.assertEqual(result["deleted"], ["v1.1.0-build.255", "v1.0.150-build.206", "v1.0.149-build.205"])
        self.assertEqual([r["id"] for r in self.rows], [151, 256, 257, 258])
        self.assertEqual([path for path, method in self.calls if method == "DELETE"],
                         [retention.BASE + f"/releases/{n}" for n in (255, 150, 149)])

    def test_dry_run_validates_without_deleting(self):
        self.assertEqual(len(retention.prune(self.api, self.read_url)["remove"]), 3)
        self.assert_no_delete()

    def test_drafts_prereleases_and_unrecognized_tags_are_untouched(self):
        for n, field in [(259, "draft"), (260, "prerelease")]:
            row = self.release(n)
            row[field] = True
            self.rows.append(row)
        row = self.release(261)
        row["tag_name"] = "experimental-preview"
        self.rows.append(row)
        retention.prune(self.api, self.read_url, apply=True)
        self.assertEqual([r["id"] for r in self.rows], [151, 256, 257, 258, 259, 260, 261])

    def test_incomplete_or_unreachable_retained_release_prevents_any_deletion(self):
        original = copy.deepcopy(self.rows)
        for index in (2, 4, 5, 6):
            self.rows = copy.deepcopy(original)
            self.rows[index]["assets"].pop()
            with self.assertRaises(RuntimeError):
                retention.prune(self.api, self.read_url, apply=True)
            self.assert_no_delete()
        self.rows = original
        def unavailable(*args):
            raise OSError("Download unavailable")
        with self.assertRaises(OSError):
            retention.prune(self.api, unavailable, apply=True)
        self.assert_no_delete()

    def test_manifest_or_checksum_mismatch_prevents_cleanup(self):
        for name in ("bybus-app-update.json", "SHA256SUMS.txt"):
            row = self.rows[-1]
            asset = next(a for a in row["assets"] if a["name"] == name)
            url = asset["browser_download_url"]
            original = self.urls[url]
            self.urls[url] = b"corrupt"
            with self.assertRaises(RuntimeError):
                retention.prune(self.api, self.read_url, apply=True)
            self.assert_no_delete()
            self.urls[url] = original

    def test_other_repository_asset_url_is_rejected_before_fetch(self):
        self.rows[-1]["assets"][0]["browser_download_url"] = "https://example.invalid/other.apk"
        with self.assertRaisesRegex(RuntimeError, "Unexpected asset URL"):
            retention.prune(self.api, self.read_url, apply=True)
        self.assert_no_delete()

    def test_changed_release_inventory_stops_before_deletion(self):
        count = 0
        def changing_api(path, method="GET"):
            nonlocal count
            if "?per_page=" in path:
                count += 1
                if count == 2:
                    self.rows.append(self.release(259))
            return self.api(path, method)
        with self.assertRaisesRegex(RuntimeError, "changed during validation"):
            retention.prune(changing_api, self.read_url, apply=True)
        self.assert_no_delete()

    def test_pagination_reads_all_releases(self):
        self.rows = [self.release(n) for n in range(1, 103)]
        rows = retention.list_releases(self.api)
        self.assertEqual(len(rows), 102)
        self.assertEqual(rows[0]["id"], 102)
        self.assertEqual(len(self.calls), 2)

    def test_changed_retained_assets_stop_before_deletion(self):
        count = 0
        def changing_api(path, method="GET"):
            nonlocal count
            if "?per_page=" in path:
                count += 1
                if count == 2:
                    self.rows[-1]["assets"][0]["digest"] = "sha256:" + "b" * 64
            return self.api(path, method)
        with self.assertRaisesRegex(RuntimeError, "assets changed"):
            retention.prune(changing_api, self.read_url, apply=True)
        self.assert_no_delete()

    def test_wrong_apk_response_stops_cleanup(self):
        def wrong_range(url, limit, headers=None):
            if headers:
                return 200, {}, b"not an APK"
            return self.read_url(url, limit, headers)
        with self.assertRaisesRegex(RuntimeError, "APK download unavailable"):
            retention.prune(self.api, wrong_range, apply=True)
        self.assert_no_delete()

    def test_three_current_plus_protected_never_delete_or_need_downloads(self):
        self.rows = [self.rows[2]] + self.rows[-3:]
        result = retention.prune(self.api, lambda *args: self.fail("No cleanup needed"), apply=True)
        self.assertEqual(result["remove"], [])
        self.assert_no_delete()

    def test_duplicate_ids_and_build_numbers_fail_closed(self):
        self.rows.append(copy.deepcopy(self.rows[-1]))
        with self.assertRaises(RuntimeError):
            retention.prune(self.api, self.read_url, apply=True)
        self.assert_no_delete()
        self.rows.pop()
        self.rows[0]["tag_name"] = self.rows[-1]["tag_name"].replace("v1.1.3", "v1.0.146")
        with self.assertRaisesRegex(RuntimeError, "Duplicate stable build numbers"):
            retention.prune(self.api, self.read_url, apply=True)


    def test_first_public_11_retires_two_old_10_and_keeps_final_10(self):
        self.rows = [self.release(n) for n in (149, 150, 151, 255)]
        result = retention.prune(self.api, self.read_url, apply=True)
        self.assertEqual(result["keep"], ["v1.1.0-build.255", retention.PROTECTED_TAG])
        self.assertEqual(result["deleted"], ["v1.0.150-build.206", "v1.0.149-build.205"])
        self.assertEqual([r["id"] for r in self.rows], [151, 255])

    def test_missing_or_nonpublic_final_10_prevents_cleanup(self):
        for field in ("missing", "draft", "prerelease"):
            self.rows = [self.release(n) for n in (149, 150, 151, 255)]
            if field == "missing": self.rows.pop(2)
            else: self.rows[2][field] = True
            with self.assertRaisesRegex(RuntimeError, "Final 1.0 release is missing"):
                retention.prune(self.api, self.read_url, apply=True)
            self.assert_no_delete()

    def test_no_public_11_yet_prevents_retiring_10(self):
        self.rows = [self.release(n) for n in (149, 150, 151)]
        preview = self.release(255)
        preview["draft"] = True
        self.rows.append(preview)
        with self.assertRaisesRegex(RuntimeError, "Publish and verify 1.1"):
            retention.prune(self.api, self.read_url, apply=True)
        self.assert_no_delete()

    def test_protected_assets_changed_during_validation_prevents_cleanup(self):
        count = 0
        def changing(path, method="GET"):
            nonlocal count
            if "?per_page=" in path:
                count += 1
                if count == 2: self.rows[2]["assets"][0]["digest"] = "sha256:" + "b" * 64
            return self.api(path, method)
        with self.assertRaisesRegex(RuntimeError, "assets changed"):
            retention.prune(changing, self.read_url, apply=True)
        self.assert_no_delete()

class CountsTest(unittest.TestCase):
    def setUp(self):
        self.fixture = RetentionTest()
        self.fixture.setUp()
        self.calls = []
        self.releases = self.fixture.rows
        self.data = ",".join(metrics.HEADER) + "\n"
        for r in self.releases:
            r["body"] = "原说明和下载链接\n\n<details>更多</details>\n"
            for i, asset in enumerate(r["assets"]):
                asset.update(id=10*r["id"] + i, download_count=(i + 1)*1700)

    def counters(self, path, method="GET", data=None):
        self.calls.append((method, path))
        if path.startswith("contents/"):
            if method == "PUT":
                self.assertEqual(path, "contents/downloads.csv")
                self.assertEqual(data["branch"], "release-counts")
                self.assertEqual(data["sha"], "b" * 40)
                self.data = base64.b64decode(data["content"]).decode()
                return {"commit": {"sha": "d" * 40}}
            self.assertIn(path, ["contents/downloads.csv?ref=release-counts",
                                 "contents/downloads.csv?ref="+"d" * 40])
            return dict(content=base64.b64encode(self.data.encode()).decode(),
                        sha="b"*40, type="file", encoding="base64")
        self.assertTrue(path.startswith("releases/"))
        r = next(i for i in self.releases if str(i["id"]) == path.split("/")[1])
        if method == "PATCH":
            self.assertEqual(set(data), {"body"})
            r["body"] = data["body"]
        return copy.deepcopy(r)

    def test_archive_then_prune_only_exact_uploads(self):
        previous = copy.deepcopy(self.releases)
        result = retention.prune(self.fixture.api, self.fixture.read_url, True, self.counters)
        self.assertEqual(len(result["deleted"]), 3)
        stored = list(csv.DictReader(io.StringIO(self.data)))
        self.assertEqual(len(stored), 2 * len(previous))
        self.assertEqual({r["file"] for r in stored}, set(retention.FILES[:2]))
        self.assertEqual({r["download_count"] for r in stored}, {"1700", "3400"})
        for r in self.releases:
            body = r["body"]
            self.assertTrue(body.startswith(previous[0]["body"]))
            self.assertEqual(body.count(metrics.BEGIN), 1)
            self.assertEqual(body.count(metrics.END), 1)
            for name in retention.FILES[:2]:
                self.assertIn("/" + r["tag_name"] + "/" + name + ".svg?", body)
            self.assertNotIn("SHA256SUMS", body)
            self.assertNotIn("/total", body)
            self.assertIn("终端更新请求", body)
            self.assertEqual(body.count("displayAssetName=false"), 2)
        self.calls.clear()
        before = self.data
        retention.prune(self.fixture.api, self.fixture.read_url, True, self.counters)
        self.assertTrue(all(m == "GET" for m, _ in self.calls))
        self.assertEqual(before, self.data)

    def test_latest_counter_replaces_snapshot_and_reuploaded_asset_is_separate(self):
        r = self.releases[0]
        stats = r["assets"][0]
        def record():
            metrics.snapshot_before_cleanup(self.counters, [r])
        record()
        stats["download_count"] += 23
        record()
        stats["download_count"] -= 10
        record()
        stats.update(id=99, download_count=9)
        record()
        rows = list(csv.DictReader(io.StringIO(self.data)))
        self.assertEqual(sorted(int(v["download_count"]) for v in rows
                                if v["file"] == "BYBUS-Android.apk"), [9, 1723])

    def test_ledger_write_or_verification_failure_never_deletes(self):
        def broken(path, method="GET", data=None):
            if method == "PUT":
                raise OSError("unavailable")
            return self.counters(path, method, data)
        with self.assertRaises(OSError):
            retention.prune(self.fixture.api, self.fixture.read_url, True, broken)
        self.fixture.assert_no_delete()
        def stale(path, method="GET", data=None):
            result = self.counters(path, method, data)
            if "?ref=ddd" in path:
                result["content"] = ""
            return result
        with self.assertRaisesRegex(ValueError, "readback"):
            retention.prune(self.fixture.api, self.fixture.read_url, True, stale)
        self.fixture.assert_no_delete()

    def test_incomplete_and_mismatched_input_fails_closed(self):
        with self.assertRaises(ValueError):
            metrics.merged("wrong\\n", [])
        with self.assertRaises(ValueError):
            metrics.decorate("untouched " + metrics.BEGIN, self.releases[0]["tag_name"])
        self.releases[0]["assets"][0].pop("download_count")
        with self.assertRaises(ValueError):
            retention.prune(self.fixture.api, self.fixture.read_url, True, self.counters)
        self.fixture.assert_no_delete()

    def test_refresh_without_removals_and_dry_run(self):
        self.releases[:] = self.releases[2:6]
        retention.prune(self.fixture.api, self.fixture.read_url, False, self.counters)
        self.assertFalse(self.calls)
        retention.prune(self.fixture.api, self.fixture.read_url, True, self.counters)
        self.assertEqual(len([1 for m, _ in self.calls if m == "PATCH"]), 4)
        self.fixture.assert_no_delete()

    def test_retiring_count_is_read_again_immediately_before_deletion(self):
        old = self.releases[0]
        def query(path, method="GET"):
            if path.endswith("/149") and method == "GET":
                old["assets"][0]["download_count"] += 35
            if path.endswith("/149") and method == "DELETE":
                self.assertIn(",1735,", self.data)
            return self.fixture.api(path, method)
        retention.prune(query, self.fixture.read_url, True, self.counters)


if __name__ == "__main__":
    unittest.main()
