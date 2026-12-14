package com.example.limbuszhcn.mods

import com.example.limbuszhcn.translation.AiConfig
import com.example.limbuszhcn.translation.AiHttpTransport
import com.example.limbuszhcn.translation.AiSavedConnection
import com.example.limbuszhcn.translation.AiTranslationException
import com.example.limbuszhcn.translation.AiUsage
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ModAiCompatibilityTest {
    private val connection = AiSavedConnection(
        AiConfig(endpoint = "https://test.example/v1", model = "chosen-model", stream = false,
            prompt = "private translation prompt payload"), "api-key-fixture")

    private fun envelope(content: String, finish: String = "stop"): String = JSONObject()
        .put("choices", JSONArray().put(JSONObject().put("finish_reason", finish)
            .put("message", JSONObject().put("content", content))))
        .put("usage", JSONObject().put("prompt_tokens", 80).put("completion_tokens", 8))
        .toString()

    @Test fun doesNotOfferAiForAnUnverifiedTarget() {
        assertNull(ModAiCompatibility.issueFor(ModActivation.Category.UNVERIFIED_TARGET))
        assertEquals(ModAiCompatibility.Issue.MISSING_GAME_RESOURCE,
            ModAiCompatibility.issueFor(ModActivation.Category.MISSING_GAME_RESOURCE))
    }

    @Test fun reusesConnectionAndOnlySendsClassifiedMetadataOnce() {
        var sent = 0
        var usage: AiUsage? = null
        val action = ModAiCompatibility.diagnose(connection, ModAiCompatibility.Issue.ENGINE_MISMATCH,
            setOf(ModStore.Kind.OBJECT), AiHttpTransport { url, key, body ->
                sent++
                val request = JSONObject(body)
                assertEquals("https://test.example/v1/chat/completions", url)
                assertEquals("api-key-fixture", key)
                assertEquals("chosen-model", request.getString("model"))
                assertFalse(body.contains("api-key-fixture"))
                assertFalse(body.contains("private translation prompt payload"))
                val info = JSONObject(request.getJSONArray("messages").getJSONObject(1).getString("content"))
                assertEquals(setOf("issue", "resource_kinds", "allowed_actions"), info.keys().asSequence().toSet())
                assertEquals("ENGINE_MISMATCH", info.getString("issue"))
                assertEquals("OBJECT", info.getJSONArray("resource_kinds").getString(0))
                envelope("""{"action":"PORT_WITH_AUTHOR_SOURCE"}""")
            }) { usage = it }
        assertEquals(1, sent)
        assertEquals(ModAiCompatibility.Action.PORT_WITH_AUTHOR_SOURCE, action)
        assertEquals(AiUsage(80, 8, 0, true), usage)
    }

    @Test fun rejectsAnyInstructionOrIncompatibleActionInsteadOfAutoApplying() {
        for (reply in listOf(
            """{"action":"INSTALL_OFFICIAL_RESOURCES"}""",
            """{"action":"NOT_SUPPORTED","command":"hidden command"}""",
            """{"action":"NOT_SUPPORTED","action":"NOT_SUPPORTED"}""",
            """{"action":"EXECUTE"}""",
            """{"action":{"name":"NOT_SUPPORTED"}}""",
            """{"action":"NOT_SUPPORTED"} trailing"""
        )) {
            val error = runCatching {
                ModAiCompatibility.diagnose(connection, ModAiCompatibility.Issue.UNSUPPORTED_RUNTIME,
                    setOf(ModStore.Kind.PLUGIN), AiHttpTransport { _, _, _ -> envelope(reply) })
            }.exceptionOrNull()
            assertTrue(error is AiTranslationException)
            assertFalse(error!!.message.orEmpty().contains("hidden command"))
        }
    }

    @Test fun rejectsTruncatedProviderContentWithoutRetrying() {
        var sent = 0
        val error = runCatching {
            ModAiCompatibility.diagnose(connection, ModAiCompatibility.Issue.MEMORY_BUDGET,
                setOf(ModStore.Kind.BUNDLE), AiHttpTransport { _, _, _ ->
                    sent++
                    envelope("""{"action":"USE_SMALLER_RELEASE"}""", finish = "length")
                })
        }.exceptionOrNull()
        assertTrue(error is AiTranslationException)
        assertEquals(1, sent)
    }
}
