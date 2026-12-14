import io
import unittest
from unittest.mock import Mock, patch
from urllib.error import HTTPError
import zipfile

import bug_diagnostics as gate


URL = "https://github.com/user-attachments/files/12345/BYBUS-1.2_.-1.120.zip"
MARKDOWN = f"[report.zip]({URL})"


def report(package="io.github.gravere.bybus", compression=zipfile.ZIP_DEFLATED):
    output = io.BytesIO()
    with zipfile.ZipFile(output, "w", compression) as archive:
        archive.writestr("README.txt", "")
        archive.writestr("logcat.txt", "")
        archive.writestr("runtime.txt", f"appVersionCode=312\r\npackage={package}\r\n")
    return output.getvalue()


class Attachments(unittest.TestCase):
    def test_old_and_new_uploads(self):
        old = URL.replace("user-attachments", "gravere/BYBUS").replace("BYBUS-1.2", "诊断")
        for body in (MARKDOWN, "<" + URL + ">", old):
            self.assertTrue(gate.has_report(body, lambda _: report()))
        self.assertTrue(gate.is_report(report(compression=zipfile.ZIP_STORED)))

    def test_wrong_or_corrupt_zip(self):
        for data in (b"not an archive", report()[:-22], report("other.package"),
                     b"PK\x03\x04" + b"x" * 256):
            self.assertFalse(gate.is_report(data))
        with patch.object(gate, "MAX_BYTES", 20):
            self.assertFalse(gate.is_report(report()))

    def test_only_public_github_file_links_are_requested(self):
        fetch = Mock()
        for url in ["", "report.zip", URL.replace(".zip", ".png"),
                    URL.replace("github.com", "github.com.attacker.invalid"),
                    URL.replace("github.com", "github.com@attacker.invalid"),
                    URL.replace("/files/", "/files/../"), URL + ".html"]:
            self.assertFalse(gate.has_report(url, fetch))
        fetch.assert_not_called()

    def test_signed_redirect_cannot_bounce_to_arbitrary_host(self):
        redirect = HTTPError(URL, 302, "", {"Location": "https://example.invalid/"}, None)
        with patch.object(gate, "OPEN", side_effect=redirect) as connection:
            with self.assertRaises(gate.Unavailable):
                gate.download(URL)
            connection.assert_called_once_with(URL, timeout=10)

    def test_attachment_outage_is_not_a_rejection(self):
        with patch.object(gate.time, "sleep"):
            with self.assertRaises(gate.Unavailable):
                gate.has_report(URL, Mock(side_effect=gate.Unavailable))

    def test_new_report_alongside_stale_link(self):
        fetch = Mock(side_effect=[b"wrong", report()])
        self.assertTrue(gate.has_report(URL + "\n" + URL.replace("12345", "98765"), fetch))


class Issues(unittest.TestCase):
    def setUp(self):
        self.issue = dict(state="open", number=149, labels=[{"name": "Bug"}], body="")
        self.writes = []

    def api(self, path, method="GET", data=None):
        if method == "GET":
            return self.issue.copy()
        self.writes.append((path, method, data))

    def handle(self, action="opened", label="bug", **fields):
        self.issue.update(fields)
        event = dict(action=action, issue=self.issue, label={"name": label}, changes={"body": {}})
        gate.process(event, self.api, lambda body: gate.has_report(body, lambda _: report()))

    def test_new_bug_relabel_and_removed_package(self):
        for action in ("opened", "labeled", "edited", "reopened"):
            self.writes.clear()
            self.handle(action)
            self.assertEqual(self.writes, [
                ("/issues/149/labels", "POST", {"labels": [gate.MISSING]}),
                ("/issues/149", "PATCH", {"state": "closed", "state_reason": "not_planned"})])

    def test_valid_report_or_unrelated_event(self):
        self.handle(body=MARKDOWN)
        self.handle("labeled", label="help wanted", body="")
        self.handle("edited", number=148)
        self.handle(labels=[{"name": "enhancement"}])
        self.assertEqual(self.writes, [])

    def test_repair_only_bot_closed_issue(self):
        marked = self.issue["labels"] + [{"name": gate.MISSING}]
        self.handle("edited", labels=marked, state="closed", body=MARKDOWN,
                    closed_by={"login": "maintainer"})
        self.assertFalse(self.writes)
        self.handle("edited", closed_by={"login": gate.BOT})
        self.assertEqual(self.writes[0][2]["state"], "open")
        self.assertEqual(self.writes[1][1], "DELETE")

    def test_change_while_downloading_suppresses_stale_action(self):
        api = Mock(side_effect=[self.issue, dict(self.issue, body=MARKDOWN)])
        gate.process(dict(action="opened", issue=self.issue), api)
        self.assertEqual(api.call_count, 2)


if __name__ == "__main__":
    unittest.main()
