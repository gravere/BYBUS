import io
import struct
import tempfile
import unittest
import wave
import zipfile
from pathlib import Path

import qa_audio_fixture as fixture


class OriginalAudioFixtureTest(unittest.TestCase):
    def test_archives_reproduce_and_contain_only_their_audio(self):
        with tempfile.TemporaryDirectory() as left, tempfile.TemporaryDirectory() as right:
            reports = [fixture.create(Path(p)) for p in (left, right)]
            self.assertEqual(*reports)
            for kind, frames in (('sfx', 57600), ('bgm', 288000)):
                info = reports[0][kind]
                with zipfile.ZipFile(Path(left) / info['archive']) as archive:
                    self.assertEqual(archive.namelist(), [f'Sound/qa/original_{kind}.wav'])
                    wav = archive.read(info['entry'])
                    self.assertEqual(wav, (Path(left) / f'bybus-qa-original-{kind}.wav').read_bytes())
                with wave.open(io.BytesIO(wav)) as audio:
                    self.assertEqual((audio.getnchannels(), audio.getsampwidth(),
                                      audio.getframerate(), audio.getnframes()), (1, 2, 48000, frames))
                    data = audio.readframes(frames)
                samples = [x[0] for x in struct.iter_unpack('<h', data)]
                self.assertGreater(max(map(abs, samples)), 5000)
                self.assertLess(max(map(abs, samples)), 20000)
                if kind == 'sfx':
                    self.assertFalse(any(samples[0:2400]))
                    self.assertFalse(any(samples[7800:12480]))
                    self.assertFalse(any(samples[17520:24240]))


if __name__ == '__main__':
    unittest.main()
