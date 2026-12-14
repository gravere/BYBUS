import unittest
from unittest.mock import patch

from qa_frame_presentation import adb_shell, exact_game_layer, measure, resumed_game, sdk_gate

LAYER = ("a19bc8 SurfaceView[com.ProjectMoon.LimbusCompany/"
         "com.ProjectMoon.LimbusCompany.LimbusCompanyActivity](BLAST) 12-09 17:27:51.782#123")
LISTING = "RequestedLayerState{" + LAYER + " parentId=122}\n"
ACTIVITY = ("topResumedActivity=ActivityRecord{fa326b u0 "
            "io.github.gravere.bybus/com.lody.virtual.client.stub.ShadowActivity$P2 t815}")


def latency(first, dt, n=61):
    visible = [first + i * dt for i in range(n)]
    return "\n".join(["16666667", *(f"{t - 17}\t{t}\t{t - 100}" for t in visible)])


class QAPresentationTests(unittest.TestCase):
    def test_full_sdk_exact_and_does_not_claim_runtime(self):
        self.assertEqual(3700000, sdk_gate("37", "37.0")["sdk_full"])
        self.assertEqual("below_minimum", sdk_gate("37", "3700000")["bybus_public_present_api_gate"])
        self.assertEqual("meets_minimum_not_runtime_tested",
                         sdk_gate("37", "37.2")["bybus_public_present_api_gate"])
        self.assertEqual("not_reported", sdk_gate("37", "")["bybus_public_present_api_gate"])
        with self.assertRaises(ValueError):
            sdk_gate("37", "36.2")

    def test_rejects_launcher_and_ambiguous_games(self):
        self.assertEqual(815, resumed_game(f"  {ACTIVITY}\n  {ACTIVITY}\n")[2])
        with self.assertRaises(ValueError):
            resumed_game(ACTIVITY.replace("ShadowActivity$P2", "LauncherDefault"))
        with self.assertRaises(ValueError):
            resumed_game(ACTIVITY + "\n" + ACTIVITY.replace("fa326b", "deadbeef"))
        self.assertEqual(LAYER, exact_game_layer(LISTING))
        for no in (LISTING.replace("(BLAST)", ""), LISTING * 2, "VRI-other#9"):
            with self.assertRaises(ValueError):
                exact_game_layer(no)
        self.assertEqual(LAYER, exact_game_layer(LISTING + LISTING.replace("#123", "#124"), LAYER))

    def test_quoted_layer_is_one_literal_remote_argument(self):
        with patch("qa_frame_presentation.subprocess.run") as run:
            run.return_value.returncode = 0
            run.return_value.stdout = "ok"
            reader = adb_shell("adb.exe", 5038, "192.0.2.3:4199")
            self.assertEqual(reader("dumpsys", "SurfaceFlinger", "--latency", LAYER), "ok")
            args = run.call_args.args[0]
            self.assertEqual(args[:6], ["adb.exe", "-P", "5038", "-s", "192.0.2.3:4199", "shell"])
            self.assertEqual(args[-1], "dumpsys SurfaceFlinger --latency '" + LAYER + "'")

    def fixture(self, activity=ACTIVITY, listings=None, latency_results=None):
        activities = iter([ACTIVITY, activity, activity])
        layers = iter([LISTING, LISTING, LISTING] if listings is None else listings)
        samples = iter([latency(2_000_000_000, 16_666_667), latency(5_000_000_000, 33_333_333),
                        latency(9_000_000_000, 16_666_667)] if latency_results is None else latency_results)

        def shell(*cmd):
            if cmd == ("getprop", "ro.build.version.sdk"):
                return "37\n"
            if cmd == ("getprop", "ro.build.version.sdk_full"):
                return "37.0\n"
            if cmd == ("dumpsys", "activity", "activities"):
                return next(activities)
            if cmd == ("dumpsys", "SurfaceFlinger", "--list"):
                return next(layers)
            if cmd == ("dumpsys", "SurfaceFlinger", "--latency", LAYER):
                return next(samples)
            raise AssertionError(f"unexpected shell action {cmd!r}")
        return shell

    def test_report_uses_only_new_frame_times_and_separates_display_period(self):
        result = measure(self.fixture(), 2, 2.5, wait=lambda _: None)
        self.assertEqual(result["bybus_public_present_api_gate"], "below_minimum")
        self.assertEqual(result["samples"][0]["mean_presented_fps"], 30.0)
        self.assertEqual(result["samples"][0]["dump_display_period_ns"], 16666667)
        self.assertEqual(result["samples"][1]["mean_presented_fps"], 60.0)
        self.assertEqual(result["samples"][1]["intervals_over_50_ms"], 0)
        self.assertLess(result["samples"][0]["actual_present_times_ns"][-1],
                        result["samples"][1]["actual_present_times_ns"][0])

    def test_rejects_activity_and_layer_change_and_stale_data(self):
        for fake in (
            self.fixture(activity=ACTIVITY.replace("fa326b", "deadbeef")),
            self.fixture(listings=[LISTING, LISTING.replace("#123", "#124")]),
            self.fixture(latency_results=[latency(2_000_000_000, 16_666_667)] * 2),
        ):
            with self.assertRaises(ValueError):
                measure(fake, 1, 2.5, wait=lambda _: None)


if __name__ == "__main__":
    unittest.main()
