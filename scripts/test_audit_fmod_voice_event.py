import struct
import unittest
import uuid

from audit_fmod_voice_event import map_voice


def chunk(kind, data):
    return kind + struct.pack("<I", len(data)) + data + b"\0" * (len(data) & 1)


def bank(*chunks):
    return chunk(b"RIFF", b"FEV " + b"".join(chunks))


def fsb(names):
    table = bytearray(4 * len(names))
    for i, name in enumerate(names):
        struct.pack_into("<I", table, i * 4, len(table))
        table.extend(name.encode("ascii") + b"\0")
    return b"FSB5" + struct.pack("<5I", 1, len(names), 0, len(table), 0) + bytes(36) + table


WAVE, INST, TIMELINE, EVENT, OTHER, BANK = (bytes([i]) * 16 for i in range(1, 7))


def fixture(names=("line_one", "line_two"), index=1, indexed=True, duplicate=False):
    assets = bank(chunk(b"SND ", bytes(8) + fsb(names)),
                  chunk(b"WAV ", WAVE + bytes(6) + struct.pack("<I", index) + bytes(4)))
    competing = (chunk(b"EVTB", OTHER + bytes(16) + TIMELINE),) if duplicate else ()
    metadata = bank(chunk(b"WAIB", INST + WAVE), chunk(b"TLNB", TIMELINE + bytes(6) + INST),
                    chunk(b"EVTB", EVENT + bytes(16) + TIMELINE),
                    chunk(b"HASH", bytes(4) + (EVENT if indexed else OTHER) + bytes(4)),
                    chunk(b"BNKI", BANK + bytes(16)), *competing)
    return metadata, assets


class VoiceEventAuditTest(unittest.TestCase):
    def test_full_unique_chain(self):
        meta, assets = fixture()
        found = map_voice(meta, assets, "line_two")
        self.assertEqual(found["fsb_index_zero_based"], 1)
        self.assertEqual(found["event"], str(uuid.UUID(bytes_le=EVENT)))

    def test_does_not_guess_a_case_variant(self):
        with self.assertRaisesRegex(ValueError, "named sample"):
            map_voice(*fixture(), "LINE_TWO")

    def test_duplicate_sample_or_event_cannot_qualify(self):
        with self.assertRaisesRegex(ValueError, "named sample"):
            map_voice(*fixture(names=("line_two", "line_two")), "line_two")
        with self.assertRaisesRegex(ValueError, "voice event"):
            map_voice(*fixture(duplicate=True), "line_two")

    def test_event_must_be_indexed(self):
        with self.assertRaisesRegex(ValueError, "indexed event"):
            map_voice(*fixture(indexed=False), "line_two")

    def test_reference_count_must_equal_asset_count(self):
        with self.assertRaisesRegex(ValueError, "sample counts"):
            map_voice(*fixture(), "line_two", fsb(("line_two",)))


if __name__ == "__main__":
    unittest.main()
