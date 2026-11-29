package com.nboard.ime

import com.nboard.ime.ai.AnthropicClient
import com.nboard.ime.ai.GeminiClient
import com.nboard.ime.ai.OpenAiCompatibleClient
import com.nboard.ime.ai.TextGenerationClient
import com.nboard.ime.ai.isValidHttpsAiBaseUrl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiClientTest {
    @Test
    fun compatibleProviderPresets_haveCompleteHttpsConfigurations() {
        OpenAiProviderPreset.entries
            .filter { it != OpenAiProviderPreset.CUSTOM }
            .forEach { preset ->
                assertTrue(preset.defaultBaseUrl.startsWith("https://"))
                assertTrue(preset.defaultModel.isNotBlank())
                assertEquals(
                    preset,
                    OpenAiProviderPreset.matchingBaseUrl(
                        "${preset.defaultBaseUrl}/"
                    )
                )
            }
    }

    @Test
    fun customEndpointValidation_rejectsInvalidPortsAndMalformedUrls() {
        assertTrue(isValidHttpsAiBaseUrl("https://example.com:8443/v1"))
        assertFalse(isValidHttpsAiBaseUrl("https://example.com:99999/v1"))
        assertFalse(isValidHttpsAiBaseUrl("https://example.com:invalid/v1"))
        assertFalse(isValidHttpsAiBaseUrl("https://%/v1"))
        assertFalse(isValidHttpsAiBaseUrl("not a url"))
        assertFalse(isValidHttpsAiBaseUrl("http://example.com/v1"))
    }

    @Test
    fun invalidProviderUrls_returnFailureInsteadOfThrowing() = runBlocking {
        assertTrue(
            OpenAiCompatibleClient("https://example.com:99999/v1", "model", "key")
                .generateText("Hello").isFailure
        )
        assertTrue(
            AnthropicClient("key", "model", "https://example.com:99999/v1/messages")
                .generateText("Hello").isFailure
        )
        assertTrue(
            GeminiClient("key", "model", "https://example.com:99999/v1")
                .generateText("Hello").isFailure
        )
    }

    @Test
    fun providerCancellation_propagatesInsteadOfReturningFailure() = runBlocking {
        val cancellingHttpClient = OkHttpClient.Builder()
            .addInterceptor { throw CancellationException("cancelled") }
            .build()
        val clients: List<TextGenerationClient> = listOf(
            OpenAiCompatibleClient("https://example.com/v1", "model", "key", cancellingHttpClient),
            AnthropicClient("key", "model", "https://example.com/v1/messages", cancellingHttpClient),
            GeminiClient("key", "model", "https://example.com/v1", cancellingHttpClient)
        )
        clients.forEach { client ->
            var cancelled = false
            try {
                client.generateText("Hello")
            } catch (error: CancellationException) {
                cancelled = true
            }
            assertTrue(cancelled)
        }
    }

    @Test
    fun anthropic_sendsMessagesRequestAndParsesTextBlocks() = runBlocking {
        val server = MockWebServer()
        server.enqueue(
            MockResponse().setBody(
                """{"content":[{"type":"text","text":"Improved text"}]}"""
            )
        )
        server.start()
        try {
            val client = AnthropicClient(
                apiKey = "anthropic-key",
                model = AnthropicModel.CLAUDE_SONNET_5.modelId,
                endpointUrl = server.url("/v1/messages").toString()
            )
            val result = client.generateText("Improve this", "Return only text", 100)

            assertEquals("Improved text", result.getOrThrow())
            val request = server.takeRequest()
            assertEquals("/v1/messages", request.path)
            assertEquals("anthropic-key", request.getHeader("x-api-key"))
            assertEquals("2023-06-01", request.getHeader("anthropic-version"))
            val body = JSONObject(request.body.readUtf8())
            assertEquals("claude-sonnet-5", body.getString("model"))
            assertEquals("Return only text", body.getString("system"))
            assertEquals(
                "Improve this",
                body.getJSONArray("messages").getJSONObject(0).getString("content")
            )
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun gemini_usesSelectedModelWithoutDeprecatedTemperature() = runBlocking {
        val server = MockWebServer()
        server.enqueue(
            MockResponse().setBody(
                """{"candidates":[{"content":{"parts":[{"text":"Fixed text"}]}}]}"""
            )
        )
        server.start()
        try {
            val client = GeminiClient(
                apiKey = "gemini-key",
                model = GeminiModel.GEMINI_3_6_FLASH.modelId,
                endpointBaseUrl = server.url("/v1beta").toString()
            )
            val result = client.generateText("Fix me", "Return only text", 100)

            assertEquals("Fixed text", result.getOrThrow())
            val request = server.takeRequest()
            assertTrue(request.path.orEmpty().contains("/models/gemini-3.6-flash:generateContent"))
            assertTrue(request.path.orEmpty().contains("key=gemini-key"))
            val body = JSONObject(request.body.readUtf8())
            assertFalse(body.getJSONObject("generationConfig").has("temperature"))
            assertEquals("Fix me", body.getJSONArray("contents")
                .getJSONObject(0)
                .getJSONArray("parts")
                .getJSONObject(0)
                .getString("text"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun openAiCompatible_sendsChatCompletionAndParsesContent() = runBlocking {
        val server = MockWebServer()
        server.enqueue(
            MockResponse().setBody(
                """{"choices":[{"message":{"role":"assistant","content":"Summary"}}]}"""
            )
        )
        server.start()
        try {
            val client = OpenAiCompatibleClient(
                baseUrl = server.url("/v1").toString(),
                model = "custom-model",
                apiKey = "provider-key"
            )
            val result = client.generateText("Summarize", "Be concise", 100)

            assertEquals("Summary", result.getOrThrow())
            val request = server.takeRequest()
            assertEquals("/v1/chat/completions", request.path)
            assertEquals("Bearer provider-key", request.getHeader("Authorization"))
            val body = JSONObject(request.body.readUtf8())
            assertEquals("custom-model", body.getString("model"))
            assertEquals("system", body.getJSONArray("messages").getJSONObject(0).getString("role"))
            assertEquals("user", body.getJSONArray("messages").getJSONObject(1).getString("role"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun openAiCompatible_surfacesProviderError() = runBlocking {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(429)
                .setBody("""{"error":{"message":"Quota exceeded"}}""")
        )
        server.start()
        try {
            val client = OpenAiCompatibleClient(
                baseUrl = server.url("/v1").toString(),
                model = "custom-model",
                apiKey = "provider-key"
            )
            val result = client.generateText("Hello")

            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("Quota exceeded"))
        } finally {
            server.shutdown()
        }
    }
}
