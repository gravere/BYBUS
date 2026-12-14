import importlib.util
import os
from pathlib import Path
import subprocess
import tempfile
import unittest


SCRIPT = Path(__file__).with_name("check-public-tree.py")
SPEC = importlib.util.spec_from_file_location("public_tree", SCRIPT)
CHECK = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(CHECK)
RULES = CHECK.MARKER + "\nAGENTS.md\n.private/\n/docs/internal.md\n"


class PublicTreeTests(unittest.TestCase):
    def test_nested_and_case_variants(self):
        paths = ["AGENTS.md", "app/agents.md", "app/AGENTS.override.md",
                 ".claude/settings.json", "app/.private/notes.txt"]
        self.assertEqual(CHECK.find_private_paths(paths, RULES), sorted(paths))

    def test_local_credentials_and_diagnostic_archives(self):
        rules = (SCRIPT.parents[1] / ".gitignore").read_text(encoding="utf-8")
        paths = ["app/.env", "prod/.env.local", "app/release.JKS", "keys/key.p8",
                 "link/id_ed25519", "app/keystore.properties", "keys/adbkey",
                 "app/google-services.json", "nested/.cursor/rules/notes",
                 "BYBUS-1.2_游戏-1.120_20261101-010101.zip", "limbus-diagnostics-12.zip"]
        safe = [".env.example", "docs/building.md", "docs/assets/bybus-icon.png"]
        self.assertEqual(CHECK.find_private_paths(paths + safe, rules), sorted(paths))

    def test_sensitive_values_and_false_positives(self):
        examples = [b"gh" + b"p_" + b"x" * 36, b"-----BEGIN " + b"RSA PRIVATE KEY-----",
                    b"192.168." + b"88.5:45201", b"D:" + b"/Users/example/project"]
        for data in examples:
            self.assertIsNotNone(CHECK.SENSITIVE.search(data))
        for data in [b"10.0.2.2:8080", b"localhost", b"192.168.1.0/24", b"public KEY"]:
            self.assertIsNone(CHECK.SENSITIVE.search(data))

    def test_exact_paths_preserve_public_docs(self):
        paths = ["docs/internal.md", "app/docs/internal.md", "docs/building.md",
                 "docs/release-notes.md", "app/src/AgentState.kt"]
        self.assertEqual(CHECK.find_private_paths(paths, RULES), ["docs/internal.md"])

    def test_missing_rules_fail_closed(self):
        with self.assertRaises(ValueError):
            CHECK.find_private_paths([], "build/\n")

    def test_index_and_commit_do_not_read_unstaged_content(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)

            def git(*args):
                return subprocess.check_output(["git", "-C", folder, *args],
                                               stderr=subprocess.DEVNULL)

            def check(*args):
                return subprocess.run([os.sys.executable, str(SCRIPT), *args],
                                      cwd=folder, capture_output=True)

            git("init", "-q")
            (root / ".gitignore").write_text(RULES, encoding="utf-8")
            (root / "README.md").write_text("Public guide\n", encoding="utf-8")
            git("add", ".gitignore", "README.md")
            git("-c", "user.name=Test", "-c", "user.email=test@example.invalid",
                "-c", "core.hooksPath=/dev/null", "commit", "-qm", "Public files")
            marker = b"gh" + b"p_" + b"X" * 36
            (root / "README.md").write_bytes(marker)
            self.assertEqual(check().returncode, 0)
            git("add", "README.md")
            (root / "README.md").write_text("Public guide again", encoding="utf-8")
            blocked = check()
            self.assertEqual(blocked.returncode, 1)
            self.assertIn(b"README.md", blocked.stderr)
            self.assertNotIn(marker, blocked.stderr)
            git("add", "README.md")
            (root / "AGENTS.md").write_text("Private instructions\n", encoding="utf-8")
            self.assertEqual(check().returncode, 0)
            git("add", "-f", "AGENTS.md")
            result = check()
            self.assertEqual(result.returncode, 1)
            self.assertIn(b"AGENTS.md", result.stderr)
            self.assertEqual(check("--revision", "HEAD").returncode, 0)
            (root / "AGENTS.md").unlink()
            self.assertEqual(check().returncode, 1)


if __name__ == "__main__":
    unittest.main()
