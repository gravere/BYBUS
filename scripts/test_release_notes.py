import unittest

from release_notes import public_release_sections, render_release_notes, update_summary


class ReleaseNotesTest(unittest.TestCase):
    def test_github_groups_changes_but_manifest_retains_labels(self):
        source = "## 更新内容\n- [修复] 技能说明换行。\n- [新增] 饰品锁定。\n- [修复] 目录缺项。"
        self.assertEqual(
            update_summary(source),
            "- [修复] 技能说明换行。\n- [新增] 饰品锁定。\n- [修复] 目录缺项。",
        )
        result = render_release_notes({"versionName": "v1.1.9", "versionCode": 271}, source)
        self.assertTrue(result.startswith("## 新增\n\n- 饰品锁定。\n\n## 修复\n\n- 技能说明换行。\n- 目录缺项。"))
        self.assertIn("/v1.1.9-build.271/BYBUS-Android.apk", result)
        self.assertIn("[下载完整安装包](", result)
        self.assertNotIn("（", result)
        self.assertNotIn("## 优化", result)
        self.assertEqual(result.count("img.shields.io/github/downloads/"), 2)
        self.assertIn("/v1.1.9-build.271/BYBUS-Android.apk.svg?", result)
        self.assertIn("/v1.1.9-build.271/bybus-app-update.json.svg?", result)
        self.assertNotIn("img.shields.io", update_summary(source))
        self.assertNotIn("终端更新请求", update_summary(source))

    def test_public_format_rejects_uncategorized_or_wordy_changes(self):
        for line in ("修复文字", "兼容：文字", "[优化] " + "字" * 43, "[新增]  "):
            with self.subTest(line=line), self.assertRaises(ValueError):
                public_release_sections("## 更新内容\n- " + line)
        with self.assertRaises(ValueError):
            public_release_sections("## 更新内容\n" + "- [更新] 一条。\n" * 9)

    def test_archived_older_labels_remain_readable(self):
        self.assertEqual(update_summary("## 更新内容\n- 兼容：旧说明。"), "- 兼容：旧说明。")


if __name__ == "__main__":
    unittest.main()
