package com.example

import com.example.data.ai.AiProvider
import com.example.data.ai.UniversalAiConfig
import com.example.data.ai.UniversalAiNormalizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UniversalAiNormalizerTest {

    @Test
    fun sanitizeApiKey_stripsBearerWhitespaceAndNewlines() {
        val raw = "  Bearer   gsk_test12345\n\r\t  "
        assertEquals("gsk_test12345", UniversalAiNormalizer.sanitizeApiKey(raw))

        val doubleBearer = "bearer Bearer sk-abc123 "
        assertEquals("sk-abc123", UniversalAiNormalizer.sanitizeApiKey(doubleBearer))
    }

    @Test
    fun detectProvider_autoDetectsPrefixesAndUrls() {
        assertEquals(AiProvider.GEMINI, UniversalAiNormalizer.detectProvider(AiProvider.AUTO, "AIzaSyExampleKey", ""))
        assertEquals(AiProvider.GROQ, UniversalAiNormalizer.detectProvider(AiProvider.AUTO, "gsk_ExampleKey", ""))
        assertEquals(AiProvider.OPENROUTER, UniversalAiNormalizer.detectProvider(AiProvider.AUTO, "sk-or-v1-Example", ""))
        assertEquals(AiProvider.ANTHROPIC, UniversalAiNormalizer.detectProvider(AiProvider.AUTO, "sk-ant-api03-Example", ""))
        assertEquals(AiProvider.DEEPSEEK, UniversalAiNormalizer.detectProvider(AiProvider.AUTO, "sk-ds", "https://api.deepseek.com"))
        assertEquals(AiProvider.OPENAI, UniversalAiNormalizer.detectProvider(AiProvider.AUTO, "sk-proj-Example", ""))
        assertEquals(AiProvider.CUSTOM, UniversalAiNormalizer.detectProvider(AiProvider.AUTO, "custom_key", "https://my-llm.example.com"))
    }

    @Test
    fun normalizeCustomChatEndpoint_handlesTrailingSlashAndV1() {
        assertEquals(
            "https://my-llm.example.com/v1/chat/completions",
            UniversalAiNormalizer.normalizeCustomChatEndpoint("https://my-llm.example.com/"),
        )
        assertEquals(
            "https://my-llm.example.com/v1/chat/completions",
            UniversalAiNormalizer.normalizeCustomChatEndpoint("https://my-llm.example.com/v1"),
        )
        assertEquals(
            "https://api.deepseek.com/chat/completions",
            UniversalAiNormalizer.normalizeCustomChatEndpoint("https://api.deepseek.com/chat/completions"),
        )
        assertEquals("", UniversalAiNormalizer.normalizeCustomChatEndpoint("javascript:alert(1)"))
    }

    @Test
    fun normalizeModelForProvider_preventsMismatchedGeminiModelOnOpenAiAndGroq() {
        assertEquals(
            AiProvider.OPENAI.defaultModel,
            UniversalAiNormalizer.normalizeModelForProvider(AiProvider.OPENAI, "gemini-2.5-flash"),
        )
        assertEquals(
            AiProvider.GROQ.defaultModel,
            UniversalAiNormalizer.normalizeModelForProvider(AiProvider.GROQ, "gemini-2.5-flash"),
        )
        assertEquals(
            AiProvider.GEMINI.defaultModel,
            UniversalAiNormalizer.normalizeModelForProvider(AiProvider.GEMINI, "gpt-4o-mini"),
        )
        assertEquals(
            "google/gemini-2.5-flash",
            UniversalAiNormalizer.normalizeModelForProvider(AiProvider.OPENROUTER, "gemini-2.5-flash"),
        )
        assertEquals(
            AiProvider.ANTHROPIC.defaultModel,
            UniversalAiNormalizer.normalizeModelForProvider(AiProvider.ANTHROPIC, "gpt-4o"),
        )
    }

    @Test
    fun resolve_buildsValidEndpointAndCandidates() {
        val cfg = UniversalAiConfig(
            selectedProvider = AiProvider.AUTO,
            apiKey = "Bearer gsk_abc123\n",
            modelName = "gemini-2.5-flash",
            autoFastModel = true,
        )
        val resolved = UniversalAiNormalizer.resolve(cfg)
        assertEquals(AiProvider.GROQ, resolved.provider)
        assertEquals("gsk_abc123", resolved.sanitizedKey)
        assertEquals("https://api.groq.com/openai/v1/chat/completions", resolved.endpointUrl)
        assertFalse(resolved.primaryModel.contains("gemini"))
        assertTrue(resolved.candidateModels.size in 1..4)
    }
}
