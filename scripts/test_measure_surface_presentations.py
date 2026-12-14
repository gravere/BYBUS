import unittest

from measure_surface_presentations import latency_delta, require_layer, stats_delta

LAYER = "SurfaceView[com.example/com.example.Game]@0(BLAST)#1"


def latency(times, seed=1_000_000_000):
    lines = ["8333333", "0 0 0", "0 9223372036854775807 0"]
    for t in times:
        lines.append(f"{seed + t + 1} {seed + t} {seed + t + 2}")
    return "\n".join(lines)


def stats(layer, total, a, b):
    return f"""
 layerName = {layer}
 packageName = com.example
 totalFrames = {total}
 droppedFrames = 0
 averageFPS = 30.123
 presentToPresent histogram:
   0ms=0 16ms={a}
    50ms=0 54ms={b}
 acquireToPresent histogram:
   100ms=2019
"""


class SurfacePresentationTest(unittest.TestCase):
    def test_identifies_only_exact_persistent_surface(self):
        require_layer(LAYER, LAYER, LAYER)
        with self.assertRaises(ValueError):
            require_layer(LAYER, LAYER, LAYER.replace("#1", "#2"))
        with self.assertRaises(ValueError):
            require_layer("Game#1", "Game#1", "Game#1")

    def test_oem_wrapper_does_not_discard_owner_timestamp_or_id(self):
        layer = "5af307 SurfaceView[com.example/com.example.Game](BLAST) 12-09 17:27:51.782#1"
        wrapped = "RequestedLayerState{" + layer + " parentId=4}"
        require_layer(layer, wrapped, layer)
        for after in (wrapped.replace("5af307", "6af307"), wrapped.replace("51.782", "51.783"),
                      wrapped.replace("#1", "#2"), wrapped + "\n" + layer):
            with self.assertRaises(ValueError):
                require_layer(layer, wrapped, after)

    def test_fresh_actual_times_and_50ms_threshold(self):
        before = latency([0, 10_000_000])
        after = latency([0, 10_000_000, 20_000_000, 70_000_000, 130_000_000,
                         580_000_000])
        result = latency_delta(before, after)
        self.assertEqual(3, result["intervals"])
        self.assertEqual(2, result["intervals_over_50_ms"])
        self.assertAlmostEqual(3 / 0.56, result["mean_presented_fps"], places=3)

    def test_rejects_stale_or_sentinel_only_latency(self):
        at = latency([0, 100_000_000, 600_000_000])
        with self.assertRaises(ValueError):
            latency_delta(at, at)
        with self.assertRaises(ValueError):
            latency_delta(at, latency([]))

    def test_diffs_only_actual_present_histogram_for_game_layer(self):
        fake = stats("Other Layer#2", 500, 400, 100)
        result = stats_delta(fake + stats(LAYER, 10, 5, 3),
                             fake + stats(LAYER, 110, 100, 8), LAYER)
        self.assertEqual(100, result["new_total_frames_counter"])
        self.assertEqual(100, result["binned_present_intervals"])
        self.assertEqual({16: 95, 54: 5}, result["bin_counts"])
        self.assertEqual(5, result["over_50_ms_binned_count"])
        self.assertAlmostEqual(100000 / (95 * 16 + 5 * 54),
                               result["mean_presented_fps_estimate"], places=3)

    def test_rejects_stats_reset_replacement_and_ambiguous_layer(self):
        before = stats(LAYER, 10, 8, 2)
        for after in (stats(LAYER, 9, 7, 2), stats(LAYER, 11, 7, 4),
                      stats(LAYER.replace("#1", "#2"), 12, 10, 2), before + before):
            with self.assertRaises(ValueError):
                stats_delta(before, after, LAYER)


if __name__ == "__main__":
    unittest.main()
