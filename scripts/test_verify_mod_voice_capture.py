import unittest

import numpy as np

from verify_mod_voice_capture import RATE, WINDOW, aligned_score, classify, fingerprint


class WaveformEvidenceTest(unittest.TestCase):
    def setUp(self):
        rng = np.random.default_rng(11009)
        self.references = {name: rng.normal(size=3 * RATE) for name in ("stock", "mod")}
        self.windows = {name: fingerprint(ref) for name, ref in self.references.items()}

    def identify(self, pcm):
        return classify({
            name: aligned_score(pcm, ref, self.windows[name])
            for name, ref in self.references.items()
        })

    def test_gain_and_leading_silence_do_not_modify_identity(self):
        for name, ref in self.references.items():
            self.assertEqual(self.identify(np.r_[np.zeros(RATE), 0.3 * ref]), name)

    def test_silence_and_identical_references_are_ambiguous(self):
        self.assertEqual(self.identify(np.zeros(3 * RATE)), "unconfirmed")
        self.references["mod"] = self.references["stock"]
        self.windows["mod"] = self.windows["stock"]
        self.assertEqual(self.identify(self.references["stock"]), "unconfirmed")

    def test_matches_from_different_playback_starts_rejected(self):
        ref = self.references["stock"]
        pcm = np.zeros(7 * RATE)
        for i, offset in enumerate(self.windows["stock"]):
            start = offset + i * RATE
            pcm[start:start + WINDOW] = ref[offset:offset + WINDOW]
        self.assertEqual(self.identify(pcm), "unconfirmed")

    def test_both_versions_in_one_capture_are_ambiguous(self):
        self.assertEqual(self.identify(np.r_[self.references["stock"], self.references["mod"]]),
                         "unconfirmed")

    def test_short_capture_is_not_partial_proof(self):
        self.assertEqual(self.identify(self.references["stock"][:WINDOW]), "unconfirmed")


if __name__ == "__main__":
    unittest.main()
