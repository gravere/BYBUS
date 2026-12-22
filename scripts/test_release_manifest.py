import unittest

from release_manifest import verify_release_manifest


class ReleaseManifestTest(unittest.TestCase):
    app = '  E: application (line=42)\n'

    def test_rejects_test_only_even_when_not_debuggable(self):
        with self.assertRaisesRegex(ValueError, 'android:testOnly'):
            verify_release_manifest(self.app + '    A: android:testOnly(0x01010272)=(type 0x12)0xffffffff')

    def test_rejects_debuggable_or_unresolved_flags(self):
        for flag in ('testOnly', 'debuggable'):
            for value in ('true', '(type 0x12)0x1', '@0x7f010023', ''):
                with self.subTest(flag=flag, value=value), self.assertRaisesRegex(ValueError, flag):
                    verify_release_manifest(self.app + f'    A: android:{flag}={value}')

    def test_allows_regular_build_and_explicit_false(self):
        verify_release_manifest(self.app + '    A: android:label="testOnly"')
        verify_release_manifest(self.app + '    A: android:testOnly(0x01010272)=(type 0x12)0x0\n'
                                '    A: android:debuggable=false')

    def test_requires_compiled_application(self):
        for tree in ('', 'E: manifest', self.app * 2):
            with self.assertRaises(ValueError):
                verify_release_manifest(tree)
