package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.yaml.snakeyaml.LoaderOptions
import org.yaml.snakeyaml.Yaml
import org.yaml.snakeyaml.constructor.SafeConstructor
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.nio.ByteBuffer
import java.util.Base64

internal enum class AalcImportKind(val title: String) { Team("队伍配置"), Configuration("完整配置"), ThemeWeights("主题包权重"), TeamCode("游戏编队码") }

internal data class AalcImportResult(val kind: AalcImportKind, val data: JSONObject,
    val warnings: List<String>, val teamCount: Int = 0) {
    val title: String get() = data.optString("remark_name").takeIf { it.isNotBlank() && it != "null" } ?: kind.title
}

/** Bounded data import only. No arbitrary constructors, code, network or implicit task execution. */
internal class AalcImport(private val schema: JSONObject) {
    fun read(bytes: ByteArray, hint: AalcImportKind? = null): AalcImportResult {
        require(bytes.isNotEmpty() && bytes.size <= MAX_BYTES) { "配置文件为空或超过 1 MB" }
        val pasted = decode(bytes).trim().removePrefix("\uFEFF")
        val shared=CruiseShareCode.decode(pasted)
        val text=shared?.let{decode(it).trim()}?:pasted
        if (hint == AalcImportKind.TeamCode && shared==null && !text.startsWith('{')) {
            require(text.length in 1..8192 && text.none { it.isISOControl() || it.isWhitespace() }) { "编队码格式不正确" }
            return AalcImportResult(AalcImportKind.TeamCode, JSONObject().put("use_team_code", true).put("team_code", text), emptyList(), 1)
        }
        val content = if (hint == AalcImportKind.ThemeWeights && !text.contains(':') && !text.startsWith('{')) {
            require(text.length <= MAX_BYTES) { "分享码过长" }
            try { decode(Base64.getDecoder().decode(text)) } catch (_: Exception) { throw IllegalArgumentException("无法读取主题包分享码") }
        } else text
        val options = LoaderOptions().apply {
            isAllowDuplicateKeys = false
            maxAliasesForCollections = 0
            nestingDepthLimit = 12
            codePointLimit = MAX_BYTES
        }
        // Android JSONObject escapes '/' as '\/' (including game team codes). SnakeYAML
        // rejects that legal JSON escape; do not route JSON exports through a YAML scanner.
        val raw = try { if(CruiseJsonImport.isObject(content))CruiseJsonImport(content).read()
            else Yaml(SafeConstructor(options)).load<Any>(content) }
        catch (_: Exception) { throw IllegalArgumentException("无法读取配置，请检查 JSON、YAML 或编队码是否完整") }
        val root = convert(raw, 0, intArrayOf(0)) as? JSONObject ?: throw IllegalArgumentException("配置需要是键值格式")
        CruiseThemeRules.preserve(raw,root)
        if(root.optString("format")=="bybus-themes")return CruiseThemeExport.read(root)
        if(root.optString("format")=="bybus-cruise")return CruiseConfigExport.read(root)
        require(shared==null&&hint!=AalcImportKind.TeamCode){"请粘贴游戏编队码或 BYBUS 巡航配置"}
        val warnings = mutableListOf<String>()
        val kind = hint ?: when {
            root.has("teams") -> AalcImportKind.Configuration
            root.has("team_number") || root.has("team_system") || root.has("chosen_sinners") || root.has("team_code") -> AalcImportKind.Team
            else -> AalcImportKind.ThemeWeights
        }
        var count = 0
        when (kind) {
            AalcImportKind.Team -> { validateTeam(root, warnings); count = 1 }
            AalcImportKind.Configuration -> {
                validate(root, schema.getJSONObject("ConfigModel"), warnings)
                val teams = root.optJSONObject("teams") ?: throw IllegalArgumentException("完整配置缺少队伍列表")
                require(teams.length() in 1..100) { "队伍数量需要在 1～100 之间" }
                teams.keys().forEach { key -> validateTeam(teams.optJSONObject(key)
                    ?: throw IllegalArgumentException("队伍 $key 格式错误"), warnings) }
                count = teams.length()
                val desktop = root.keys().asSequence().filter { key -> DESKTOP_KEYS.any { key.startsWith(it) } }.toList()
                if (desktop.isNotEmpty()) warnings += "保留了 ${desktop.size} 项电脑端设置，安卓不会执行关机或模拟器控制"
            }
            AalcImportKind.ThemeWeights -> validateWeights(root)
            AalcImportKind.TeamCode -> Unit
        }
        return AalcImportResult(kind, root, warnings.distinct(), count)
    }

    private fun validateTeam(team: JSONObject, warnings: MutableList<String>) {
        validate(team, schema.getJSONObject("TeamSetting"), warnings)
        for (key in listOf("chosen_sinners", "sinner_order")) if (team.has(key)) {
            val values = team.getJSONArray(key)
            require(values.length() == 12 && (0 until 12).all { values.getInt(it) in 0..12 }) { "$key 需要包含 12 个有效数值" }
        }
        require(team.optString("team_code").length <= 8192 && team.optString("remark_name").length <= 160) { "队伍名称或编队码过长" }
        if (team.has("custom_theme_pack_weight")) validateWeights(team.getJSONObject("custom_theme_pack_weight"))
        if (team.optBoolean("avoid_skill_3") && team.optBoolean("prioritize_skill_3")) warnings += "队伍同时设置了优先和避免 3 技能，需要在启动前选择一种"
        if (team.optBoolean("only_system_fuse") && team.optBoolean("do_not_system_fuse")) warnings += "队伍的体系合成设置相互冲突，需要先调整"
    }

    private fun validate(data: JSONObject, fields: JSONObject, warnings: MutableList<String>) {
        data.keys().forEach { key ->
            val spec = fields.optJSONObject(key)
            if (spec == null) { if (key !in setOf("custom_theme_pack_weight",CruiseThemeRules.ORDER)) warnings += "保留未识别设置：$key"; return@forEach }
            val value = data.get(key)
            val type = spec.getString("type")
            val ok = when {
                value == JSONObject.NULL -> type.contains("Optional")
                type == "bool" -> value is Boolean
                type == "int" -> isInteger(value)
                type == "str" || type == "Optional[str]" -> value is String
                type == "int | bool" -> value is Boolean || isInteger(value)
                type.startsWith("List[") -> value is JSONArray && (0 until value.length()).all { i ->
                    val item = value.get(i)
                    when (type) { "List[int]" -> isInteger(item); "List[bool]" -> item is Boolean
                        "List[float]" -> item is Number && item.toDouble().isFinite(); "List[str]" -> item is String; else -> false }
                }
                type == "float" -> value is Number && value.toDouble().isFinite()
                type.startsWith("dict[") -> value is JSONObject
                else -> false
            }
            require(ok) { "配置项 $key 的类型不正确" }
        }
    }
    private fun validateWeights(value: JSONObject) {
        require(value.length() in 1..3000) { "主题包权重为空或条目过多" }
        fun walk(o: Any, depth: Int) {
            require(depth <= 8) { "主题包分组层级过多" }
            when(o) {
                is JSONObject -> o.keys().forEach { if(it!=CruiseThemeRules.ORDER)walk(o.get(it), depth + 1) }
                is Number -> require(o.toDouble().isFinite() && o.toDouble() in -1e6..1e6) { "主题包权重超出范围" }
                else -> throw IllegalArgumentException("主题包权重需要是数字")
            }
        }
        walk(value, 0)
    }
    private fun convert(value: Any?, depth: Int, count: IntArray): Any {
        require(depth <= 12 && ++count[0] <= 20000) { "配置内容过多" }
        return when(value) {
            null -> JSONObject.NULL
            is Map<*, *> -> JSONObject().apply { value.forEach { (key, item) ->
                require(key is String || isInteger(key)) { "配置键格式不正确" }
                val name = key.toString(); require(name.length in 1..160) { "配置键过长" }
                require(!has(name)) { "配置包含重复键：$name" }
                put(name, convert(item, depth + 1, count))
            } }
            is List<*> -> JSONArray().apply { value.forEach { put(convert(it, depth + 1, count)) } }
            is String -> value.also { require(it.length <= 8192 && !it.contains('\u0000')) { "配置文字过长或含无效字符" } }
            is Boolean -> value
            is Number -> value.also { require(it.toDouble().isFinite()) { "配置包含无效数字" } }
            else -> throw IllegalArgumentException("配置包含不支持的数据类型")
        }
    }
    private fun isInteger(v: Any?): Boolean = (v is Byte || v is Short || v is Int || v is Long) &&
        (v as Number).toLong() in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong()
    private fun decode(bytes: ByteArray): String = try { StandardCharsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString() }
    catch (_: Exception) { throw IllegalArgumentException("配置文件需要使用 UTF-8 编码") }
    companion object {
        const val MAX_BYTES = 1024 * 1024
        private val DESKTOP_KEYS = listOf("window_", "win_", "set_win", "simulator", "mumu_", "bluestacks_", "after_completion_power", "shutdown_", "minimize_to_tray", "autostart")
    }
}
