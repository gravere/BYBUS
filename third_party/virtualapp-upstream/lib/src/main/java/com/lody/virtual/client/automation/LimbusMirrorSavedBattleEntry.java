package com.lody.virtual.client.automation;

import org.json.JSONArray;
import org.json.JSONObject;

/** A recovered exploration does not authorize entering a battle of unknown cost.
 * The guest matches the same free formation against its live hit-test before DOWN. */
public final class LimbusMirrorSavedBattleEntry {
    public static final String SCOPE = "sameMirrorMapScope";
    public static final String PROOF = "sameMirrorFreeEntry";
    private static final String PURPOSE = "plan_battle_entry";
    private static final String FORMATION = "MainUI.FormationUIPanel";
    private static final String SAVE = "Cruise.MirrorSave";
    private static final String MAP = "Dungeon.Mirror.MirrorDungeonUIManager";
    private LimbusMirrorSavedBattleEntry() {}

    public static boolean required(JSONObject task, JSONObject request) {
        return PURPOSE.equals(request.optString("purpose")) && (task.has(SCOPE) || request.has(PROOF));
    }

    public static boolean matches(JSONObject task, JSONObject frame, JSONObject request) {
        Object expected = request.opt(PROOF);
        if (!(expected instanceof String) || !(request.opt("path") instanceof String)) return false;
        return expected.equals(proof(task, frame, integer(request, "control", 0), request.optString("path")));
    }

    public static String proof(JSONObject task, JSONObject frame, int control, String path) {
        JSONObject scope = task.optJSONObject(SCOPE);
        final int pid = integer(frame, "pid", 0);
        final long display = exact(frame, "displayEpoch", -1);
        final int dungeon = scope == null ? 0 : integer(scope, "dungeon", 0);
        final int floor = scope == null ? -1 : integer(scope, "floor", -1);
        if (scope == null || control == 0 || path == null || !path.endsWith("/[Button]StartBattle") ||
                !task.optString("status").equals("running") || task.optString("id").isEmpty() ||
                !task.optString("id").equals(scope.optString("task")) ||
                pid <= 0 || integer(scope, "pid", 0) != pid || display < 0 || dungeon <= 0 || floor < 0 ||
                integer(frame, "navigationSchema", 0) != 1 || frame.optBoolean("truncated") ||
                frame.optBoolean("touchActive") || frame.optBoolean("displayTransition") ||
                !(frame.optBoolean("focused") || frame.optBoolean("privateDisplay"))) return null;
        JSONObject battle = frame.optJSONObject("battle");
        if (battle != null && (battle.optBoolean("active") || battle.optInt("egoAnimation") != 0 ||
                battle.optBoolean("outroPlaying") || battle.optBoolean("outroTouch"))) return null;

        JSONArray models = frame.optJSONArray("models"), controls = frame.optJSONArray("controls");
        if (models == null || controls == null) return null;
        JSONObject panel = null, save = null, map = null;
        for (int i = 0; i < models.length(); ++i) {
            JSONObject row = models.optJSONObject(i);
            if (row == null) return null;
            String type = row.optString("type");
            if (FORMATION.equals(type)) {
                if (panel != null) return null;
                panel = row;
            } else if (SAVE.equals(type)) {
                if (save != null) return null;
                save = row;
            } else if (MAP.equals(type)) {
                if (map != null) return null;
                map = row;
            } else if (conflicting(type, row)) return null;
        }
        String run = runIdentity(save, dungeon, floor);
        if (panel == null || run == null || (map != null && !run.equals(runIdentity(map, dungeon, floor)))) return null;
        // The initial floor still shares the exact old run tuple. On a later
        // floor the already-confirmed exploration can pick a new theme/difficulty.
        if (integer(save, "floor", -1) == floor && !run.equals(dungeon + ":" + scope.optString("run"))) return null;
        final int instance = integer(panel, "instance", 0), stage = integer(panel, "stage", 0);
        final long formation = exact(panel, "formationId", Long.MIN_VALUE);
        if (instance == 0 || stage <= 0 || integer(panel, "start", 0) != control ||
                exact(panel, "cost", -1) != 0 || !Boolean.TRUE.equals(panel.opt("battle")) ||
                !Boolean.TRUE.equals(panel.opt("mirrorFormation")) || !Boolean.FALSE.equals(panel.opt("showDeck")) ||
                !Boolean.TRUE.equals(panel.opt("canStart")) || panel.has("dailyKind") ||
                (panel.has("formationId") && formation == Long.MIN_VALUE)) return null;

        int seen = 0;
        for (int i = 0; i < controls.length(); ++i) {
            JSONObject row = controls.optJSONObject(i);
            if (row == null) return null;
            boolean idMatches = integer(row, "id", 0) == control;
            boolean pathMatches = path.equals(path(row.optJSONArray("path")));
            if (!idMatches && !pathMatches) continue;
            if (!idMatches || !pathMatches || !Boolean.TRUE.equals(row.opt("enabled")) ||
                    !Boolean.TRUE.equals(row.opt("located")) || !Boolean.TRUE.equals(row.opt("centered")) ||
                    (row.has("navigationReachable") && !Boolean.TRUE.equals(row.opt("navigationReachable")))) return null;
            ++seen;
        }
        return seen == 1 ? pid + ":" + display + ":" + instance + ":" + stage + ":" + control + ":" +
                formation + ":" + run + ":" + path : null;
    }

    private static boolean conflicting(String type, JSONObject row) {
        return type.contains("RewardPopup") || type.contains("MirrorDungeonFinishedPanel") ||
                type.contains("MirrorDungeonEntranceScrollUIPanel") || type.contains("BattleResultUIPanel") ||
                type.contains("AskAfterDefeatBattlePopup") || type.contains("TextOkUIPopup") ||
                type.contains("ObservationEgoGiftUI") || type.contains("MirrorDungeonStartBuffCardUIPanel") ||
                "MainUI.SelectEgoGiftCategorySetUIPanel".equals(type) ||
                "LoginSceneManager".equals(type) || "ChoiceEvent.ChoiceEventController".equals(type) && row.optBoolean("active");
    }

    private static String runIdentity(JSONObject row, int dungeon, int minimumFloor) {
        if (row == null || integer(row, "dungeon", 0) != dungeon || !Boolean.TRUE.equals(row.opt("running")) ||
                !Boolean.FALSE.equals(row.opt("cleared")) || !Boolean.FALSE.equals(row.opt("ended")) ||
                !(row.opt("hard") instanceof Boolean) || !(row.opt("infinity") instanceof Boolean)) return null;
        int floor = integer(row, "floor", -1), cleared = integer(row, "clearedFloor", -2), theme = integer(row, "theme", 0);
        return floor >= minimumFloor && floor <= 14 && cleared >= -1 && cleared <= floor && theme > 0 ?
                dungeon + ":" + floor + ":" + cleared + ":" + theme + ":" + row.opt("hard") + ":" + row.opt("infinity") : null;
    }

    private static long exact(JSONObject row, String key, long fallback) {
        Object value = row.opt(key);
        return value instanceof Integer || value instanceof Long ? ((Number) value).longValue() : fallback;
    }

    private static int integer(JSONObject row, String key, int fallback) {
        long value = exact(row, key, fallback);
        return value >= Integer.MIN_VALUE && value <= Integer.MAX_VALUE ? (int) value : fallback;
    }

    private static String path(JSONArray a) {
        if (a == null) return "";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < a.length(); ++i) {
            if (!(a.opt(i) instanceof String)) return "";
            if (i > 0) b.append('/');
            b.append(a.optString(i));
        }
        return b.toString();
    }
}
