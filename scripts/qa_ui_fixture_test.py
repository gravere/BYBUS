import tempfile
import unittest
from pathlib import Path

from fontTools.ttLib import TTFont
from qa_ui_fixture import make_font, make_icon


class OriginalUiFixtureTest(unittest.TestCase):
    def test_two_fonts_have_same_advance_but_different_glyphs(self):
        with tempfile.TemporaryDirectory() as directory:
            paths = [Path(directory) / name for name in ("a.ttf", "b.ttf", "a2.ttf")]
            for path, variant in zip(paths, (0, 1, 0)):
                make_font(path, variant)
            self.assertEqual(paths[0].read_bytes(), paths[2].read_bytes())
            with TTFont(paths[0]) as a, TTFont(paths[1]) as b:
                self.assertEqual(a.getBestCmap(), b.getBestCmap())
                name = a.getBestCmap()[0xE031]
                self.assertEqual(a["hmtx"][name], b["hmtx"][name])
                self.assertNotEqual(a["glyf"][name].getCoordinates(a["glyf"])[0],
                                    b["glyf"][name].getCoordinates(b["glyf"])[0])

    def test_icons_are_distinct_and_deterministic(self):
        with tempfile.TemporaryDirectory() as directory:
            paths = [Path(directory) / name for name in ("a.png", "b.png", "a2.png")]
            for path, variant in zip(paths, (0, 1, 0)):
                make_icon(path, variant)
            self.assertEqual(paths[0].read_bytes(), paths[2].read_bytes())
            self.assertNotEqual(paths[0].read_bytes(), paths[1].read_bytes())


if __name__ == "__main__":
    unittest.main()
