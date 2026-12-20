"""Host-only guard regression; this does not certify an Android runtime."""
import shutil
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path


class KeywordRegexGateTest(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory(prefix='bybus-regex-gate-')
        self.addCleanup(self.directory.cleanup)
        self.root = Path(self.directory.name)
        source = Path(__file__).resolve().parent.parent
        (self.root / 'scripts').mkdir()
        self.script = self.root / 'scripts/generate-keyword-regex-check.py'
        shutil.copyfile(source / 'scripts/generate-keyword-regex-check.py', self.script)
        self.container = self.root / 'app/src/main/java/com/example/limbuszhcn/container'
        self.container.mkdir(parents=True)
        for name in ('SourceKeywordLinks', 'LiveKeywordSources', 'StatusLinkConservation',
                     'KeywordModelScope', 'SkillRichKeywordEvidence', 'LiveTranslationStore',
                     'LegacyKeywordMarkup', 'TranslationJsonPairer'):
            shutil.copyfile(source / self.container.relative_to(self.root) / (name + '.kt'),
                            self.container / (name + '.kt'))

    def generate(self):
        return subprocess.run([sys.executable, str(self.script), '--output', str(self.root / 'out')],
                              capture_output=True, text=True, encoding='utf-8')

    def test_current_production_patterns_generate(self):
        result = self.generate()
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertTrue((self.root / 'out/KeywordRegexCheck.java').is_file())

    def test_each_reported_script_alias_is_rejected_before_device_execution(self):
        file = self.container / 'SourceKeywordLinks.kt'
        original = file.read_text('utf-8')
        for script in ('Han', 'Hangul', 'Hiragana', 'Katakana'):
            with self.subTest(script=script):
                file.write_text(original + '\nval bad = Regex("""[\\p{Is' + script + '}]""")\n', 'utf-8')
                result = self.generate()
                self.assertNotEqual(0, result.returncode)
                self.assertIn('Android-incompatible script regex alias', result.stderr)
                self.assertIn('SourceKeywordLinks:', result.stderr)
                self.assertFalse((self.root / 'out/KeywordRegexCheck.java').exists())


if __name__ == '__main__':
    unittest.main()
