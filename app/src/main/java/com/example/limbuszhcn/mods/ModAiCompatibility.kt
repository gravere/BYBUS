package com.example.limbuszhcn.mods

import com.example.limbuszhcn.translation.AiHttpTransport
import com.example.limbuszhcn.translation.AiSavedConnection
import com.example.limbuszhcn.translation.AiServiceException
import com.example.limbuszhcn.translation.AiTranslationClient
import com.example.limbuszhcn.translation.AiTranslationException
import com.example.limbuszhcn.translation.AiUsage
import com.example.limbuszhcn.translation.aiServiceFailure
import com.example.limbuszhcn.translation.parseAiResponseObject
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.CancellationException

/** Optional advisory request. A model can choose a local suggestion, never edit a Mod or game data. */
internal object ModAiCompatibility {
    enum class Action(val label: String, val meaning: String) {
        INSTALL_OFFICIAL_RESOURCES("先从游戏内下载对应资源，再在 BYBUS 重新检查。", "The expected base asset may be absent locally."),
        USE_MATCHING_RELEASE("换用作者针对当前 Android 游戏版本发布的包，再尝试导入。", "Use an author release tailored to the current Android build."),
        PORT_WITH_AUTHOR_SOURCE("需要作者源素材及当前 Android 版的资源映射，请作者提供适配版。", "An asset port requires source material and verified platform mappings."),
        CHECK_ORIGINAL_ARCHIVE("请重新取得作者原包，检查是否完整，再重新导入。", "A fresh original archive can resolve damaged or incomplete input."),
        USE_SMALLER_RELEASE("可换用作者发布的较小资源包；不要跳过内存检查。", "Use a smaller author release rather than increasing resource limits."),
        NOT_SUPPORTED("此类型暂不能在 BYBUS 启用，原包可以保留。", "Leave the Mod inactive when a handler is unavailable."),
    }

    enum class Issue(internal val actions: Set<Action>) {
        MISSING_GAME_RESOURCE(setOf(Action.INSTALL_OFFICIAL_RESOURCES, Action.USE_MATCHING_RELEASE)),
        ENGINE_MISMATCH(setOf(Action.PORT_WITH_AUTHOR_SOURCE, Action.USE_MATCHING_RELEASE)),
        UNSUPPORTED_RUNTIME(setOf(Action.NOT_SUPPORTED)),
        MEMORY_BUDGET(setOf(Action.USE_SMALLER_RELEASE, Action.NOT_SUPPORTED)),
        INCOMPATIBLE_DATA(setOf(Action.CHECK_ORIGINAL_ARCHIVE, Action.USE_MATCHING_RELEASE, Action.PORT_WITH_AUTHOR_SOURCE)),
    }

    fun issueFor(category: ModActivation.Category): Issue? = when(category) {
        ModActivation.Category.MISSING_GAME_RESOURCE -> Issue.MISSING_GAME_RESOURCE
        ModActivation.Category.MISSING_DEPENDENCY, ModActivation.Category.UNVERIFIED_TARGET -> null
        ModActivation.Category.ENGINE_MISMATCH -> Issue.ENGINE_MISMATCH
        ModActivation.Category.UNSUPPORTED_RUNTIME -> Issue.UNSUPPORTED_RUNTIME
        ModActivation.Category.MEMORY_BUDGET -> Issue.MEMORY_BUDGET
        ModActivation.Category.INCOMPATIBLE_DATA -> Issue.INCOMPATIBLE_DATA
    }

    fun diagnose(
        connection: AiSavedConnection,
        issue: Issue,
        kinds: Set<ModStore.Kind>,
        transport: AiHttpTransport = AiHttpTransport { address, key, body ->
            AiTranslationClient.post(address, key, body, idleMillis = 30_000, totalMillis = 45_000)
        },
        onUsage: (AiUsage) -> Unit = {},
    ): Action {
        val settings = connection.config.validated()
        require(connection.key.isNotBlank() && connection.key.length <= 1024 && connection.key.none(Char::isWhitespace)) {
            "请先在 AI 翻译中设置有效的 API Key。"
        }
        if (Thread.currentThread().isInterrupted) throw CancellationException()

        // No prompt text from packages, filenames, diagnostics, translation preferences or device records.
        val data = JSONObject()
            .put("issue", issue.name)
            .put("resource_kinds", JSONArray(kinds.map { it.name }.sorted()))
            .put("allowed_actions", JSONArray(issue.actions.map { it.name }.sorted()))
        val system = "Choose one allowed action for the known compatibility issue. " +
            "Do not invent resources, identifiers or repairs. If a runtime is unsupported, leave it inactive. " +
            "Return strictly one JSON object with a single string field named action, and no other fields. " +
            issue.actions.joinToString(" ") { "${it.name}: ${it.meaning}" }
        val body = JSONObject().put("model", settings.model)
            .put("response_format", JSONObject().put("type", "json_object"))
            .put("max_completion_tokens", 512)
            .put("messages", JSONArray()
                .put(JSONObject().put("role", "system").put("content", system))
                .put(JSONObject().put("role", "user").put("content", data.toString())))
        if (settings.stream) body.put("stream", true).put("stream_options", JSONObject().put("include_usage", true))

        val response = try {
            parseAiResponseObject(transport.post(settings.endpoint + "/chat/completions", connection.key, body.toString()),
                maxCharacters = 32 * 1024).also { aiServiceFailure(it)?.let { error -> throw error } }
        } catch (e: CancellationException) {
            throw e
        } catch (e: AiServiceException) {
            onUsage(AiUsage())
            throw AiTranslationException(e.reason.description)
        } catch (_: Exception) {
            onUsage(AiUsage())
            throw AiTranslationException("AI 兼容检查未返回有效结果；没有更改任何资源。")
        }
        val billed = response.optJSONObject("usage")
        val input = billed?.optLong("prompt_tokens", -1) ?: -1
        val output = billed?.optLong("completion_tokens", -1) ?: -1
        val cached = billed?.optJSONObject("prompt_tokens_details")?.optLong("cached_tokens") ?: 0
        val known = input in 0..1_000_000_000 && output in 0..1_000_000_000
        onUsage(if (known) AiUsage(input, output, cached.coerceIn(0, input), true) else AiUsage())

        val choices = response.optJSONArray("choices") ?: invalid()
        if (choices.length() != 1) invalid()
        val choice = choices.optJSONObject(0) ?: invalid()
        if (choice.optString("finish_reason") != "stop") invalid()
        val message = choice.optJSONObject("message") ?: invalid()
        if (!message.isNull("refusal") && message.optString("refusal").isNotBlank()) invalid()
        val content = message.opt("content") as? String ?: invalid()
        if (content.length !in 1..256) invalid()
        val plan = try { parseAiResponseObject(content, maxCharacters = 256) } catch (_: Exception) { invalid() }
        if (plan.length() != 1) invalid()
        val action = plan.opt("action") as? String ?: invalid()
        return issue.actions.singleOrNull { it.name == action } ?: invalid()
    }

    private fun invalid(): Nothing = throw AiTranslationException("AI 未返回可验证的兼容建议；没有更改任何资源。")
}
