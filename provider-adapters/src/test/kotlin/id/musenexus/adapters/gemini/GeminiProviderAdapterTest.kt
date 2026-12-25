package id.musenexus.adapters.gemini

import id.musenexus.domain.model.ChatMessage
import id.musenexus.domain.model.FinishReason
import id.musenexus.domain.model.IdempotencyKey
import id.musenexus.domain.model.MessageRole
import id.musenexus.domain.model.ModelId
import id.musenexus.domain.model.ProviderId
import id.musenexus.domain.model.UsageSource
import id.musenexus.domain.provider.AdapterType
import id.musenexus.domain.provider.AuthScheme
import id.musenexus.domain.provider.ConnectionTestResult
import id.musenexus.domain.provider.GenerationRequest
import id.musenexus.domain.provider.ProviderCapabilities
import id.musenexus.domain.provider.ProviderConfig
import id.musenexus.domain.provider.ProviderErrorCategory
import id.musenexus.domain.provider.StreamEvent
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class GeminiProviderAdapterTest {

    private lateinit var server: MockWebServer
    private lateinit var otherServer: MockWebServer
    private lateinit var adapter: GeminiProviderAdapter

    private val dummyKey = "AIza" + "SyDummyMockTestKey_" + "1234567890"

    @Before
    fun setUp() {
        server = MockWebServer()
        otherServer = MockWebServer()
        server.start()
        otherServer.start()
        adapter = GeminiProviderAdapter()
    }

    @After
    fun tearDown() {
        server.shutdown()
        otherServer.shutdown()
    }

    private fun config(
        capabilities: ProviderCapabilities = GeminiProviderAdapter.DEFAULT_CAPABILITIES,
        readTimeoutMs: Long = 5_000L
    ): ProviderConfig = ProviderConfig(
        id = ProviderId("gemini"),
        displayName = "Gemini Mock",
        adapterType = AdapterType.GEMINI,
        baseUrl = server.url("/v1beta").toString().trimEnd('/'),
        authScheme = AuthScheme.GEMINI_API_KEY_HEADER,
        allowCleartextLocal = true,
        connectTimeoutMs = 2_000L,
        readTimeoutMs = readTimeoutMs,
        declaredCapabilities = capabilities
    )

    private fun sampleRequest(
        modelId: String = "gemini-2.5-flash",
        stream: Boolean = true,
        temperature: Double? = 0.2,
        maxOutputTokens: Int? = 256,
        systemPrompt: String? = "Jawab ringkas.",
        messages: List<ChatMessage> = listOf(
            ChatMessage(MessageRole.USER, "Hai"),
            ChatMessage(MessageRole.ASSISTANT, "Halo!"),
            ChatMessage(MessageRole.USER, "Apa kabar?")
        )
    ): GenerationRequest = GenerationRequest(
        idempotencyKey = IdempotencyKey("idem-gemini-1"),
        modelId = ModelId(modelId),
        messages = messages,
        systemPrompt = systemPrompt,
        temperature = temperature,
        maxOutputTokens = maxOutputTokens,
        stream = stream
    )

    @Test
    fun testConnectionUsesHeaderAuthWithoutKeyInUrlAndNormalizes401() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"models":[{"name":"models/gemini-2.5-flash","supportedGenerationMethods":["generateContent"]}],"nextPageToken":"tok2"}"""
            )
        )
        val ok = adapter.testConnection(config(), dummyKey)
        assertTrue(ok is ConnectionTestResult.Success)
        assertNull((ok as ConnectionTestResult.Success).availableModelsCount)

        val recorded = server.takeRequest()
        assertEquals("GET", recorded.method)
        assertEquals("/v1beta/models?pageSize=1", recorded.path)
        assertEquals(dummyKey, recorded.getHeader("x-goog-api-key"))
        assertFalse(recorded.path!!.contains("key="))
        assertFalse(recorded.path!!.contains(dummyKey))

        server.enqueue(
            MockResponse().setResponseCode(401).setBody(
                """{"error":{"code":401,"message":"API key not valid: $dummyKey","status":"UNAUTHENTICATED"}}"""
            )
        )
        val unauth = adapter.testConnection(config(), dummyKey)
        assertTrue(unauth is ConnectionTestResult.Failure)
        val err = (unauth as ConnectionTestResult.Failure).error
        assertEquals(ProviderErrorCategory.AUTHENTICATION, err.category)
        assertEquals("UNAUTHENTICATED", err.providerErrorCode)
        assertFalse(err.sanitizedMessage.contains(dummyKey))
    }

    @Test
    fun listModelsPaginatesFiltersEmbeddingsAndMapsOfficialMetadata() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"models":[
                    {"name":"models/gemini-2.5-flash","displayName":"Gemini 2.5 Flash","inputTokenLimit":1048576,"supportedGenerationMethods":["generateContent","countTokens"],"temperature":1.0,"maxTemperature":2.0,"thinking":true},
                    {"name":"models/text-embedding-004","displayName":"Embedding","supportedGenerationMethods":["embedContent"]}
                ],"nextPageToken":"page2"}"""
            )
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"models":[
                    {"name":"models/gemini-legacy","displayName":"Gemini Legacy","supportedGenerationMethods":["generateContent"]}
                ]}"""
            )
        )

        val models = adapter.listModels(config(), dummyKey).getOrThrow()
        assertEquals(listOf("gemini-2.5-flash", "gemini-legacy"), models.map { it.id.value })

        val flash = models.first()
        assertEquals(1_048_576, flash.contextWindowTokens)
        assertTrue(flash.capabilitiesOverride!!.supportsStreaming)
        assertTrue(flash.capabilitiesOverride!!.supportsReasoningTokens)
        assertTrue(flash.capabilitiesOverride!!.supportsTemperature)

        val legacy = models.last()
        assertNull(legacy.contextWindowTokens)
        assertFalse(legacy.capabilitiesOverride!!.supportsReasoningTokens)
        assertFalse(legacy.capabilitiesOverride!!.supportsTemperature)

        assertEquals("/v1beta/models", server.takeRequest().path)
        assertEquals("/v1beta/models?pageToken=page2", server.takeRequest().path)
    }

    @Test
    fun streamGenerateContentHandlesSseWithoutDoneReasoningAndExactUsage() = runBlocking {
        val sse = ": gemini keep-alive\r\n\r\n" +
            "data: {\"responseId\":\"resp-g-1\",\"candidates\":[{\"index\":0,\"content\":{\"role\":\"model\",\"parts\":[{\"text\":\"Mikir...\",\"thought\":true}]}}]}\r\n\r\n" +
            "data: {\"candidates\":[{\"index\":0,\"content\":{\"role\":\"model\",\"parts\":[{\"text\":\"Baik, \"}]}}]}\r\n\r\n" +
            "data: {\"candidates\":[{\"index\":0,\"content\":{\"role\":\"model\",\"parts\":[{\"text\":\"terima kasih!\"}]},\"finishReason\":\"STOP\"}],\"usageMetadata\":{\"promptTokenCount\":10,\"candidatesTokenCount\":5,\"thoughtsTokenCount\":20,\"totalTokenCount\":35}}\r\n\r\n"

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "text/event-stream")
                .setBody(sse)
                .throttleBody(9, 1, TimeUnit.MILLISECONDS)
        )

        val events = adapter.streamChat(config(), dummyKey, sampleRequest()).toList()
        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertEquals("/v1beta/models/gemini-2.5-flash:streamGenerateContent?alt=sse", req.path)
        assertEquals(dummyKey, req.getHeader("x-goog-api-key"))
        assertFalse(req.path!!.contains(dummyKey))

        val payload = req.body.readUtf8()
        assertTrue(payload.contains("\"systemInstruction\""))
        assertTrue(payload.contains("\"role\":\"model\""))
        assertTrue(payload.contains("\"maxOutputTokens\":256"))

        assertEquals(StreamEvent.Started("resp-g-1"), events.first())
        assertEquals("Mikir...", events.filterIsInstance<StreamEvent.ReasoningDelta>().single().text)
        assertEquals("Baik, terima kasih!", events.filterIsInstance<StreamEvent.TextDelta>().joinToString("") { it.text })
        val completed = events.last() as StreamEvent.Completed
        assertEquals(FinishReason.STOP, completed.finishReason)
        assertEquals(UsageSource.REPORTED_BY_PROVIDER, completed.usage.source)
        // Must preserve Gemini totalTokenCount (includes thoughtsTokenCount)
        assertEquals(10, completed.usage.inputTokens)
        assertEquals(5, completed.usage.outputTokens)
        assertEquals(35, completed.usage.totalTokens)
    }

    @Test
    fun differentiatesBlockedEmptyAndTransportErrorsClearly() = runBlocking {
        // 1. Prompt blocked via promptFeedback.blockReason
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"promptFeedback":{"blockReason":"SAFETY","safetyRatings":[{"category":"HARM_CATEGORY_DANGEROUS_CONTENT","probability":"HIGH","blocked":true}]}}"""
            )
        )
        val blocked = adapter.streamChat(config(), dummyKey, sampleRequest(stream = false)).toList()
        val blockedErr = (blocked.single() as StreamEvent.Failed).error
        assertEquals(200, blockedErr.httpStatus)
        assertEquals("PROMPT_BLOCKED_SAFETY", blockedErr.providerErrorCode)
        assertTrue(blockedErr.sanitizedMessage.contains("HARM_CATEGORY_DANGEROUS_CONTENT"))

        // 2. Candidate stopped due to SAFETY safety finishReason
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                "data: {\"candidates\":[{\"index\":0,\"content\":{\"role\":\"model\",\"parts\":[{\"text\":\"Sebagian\"}]},\"finishReason\":\"SAFETY\"}]}\n\n"
            )
        )
        val candBlocked = adapter.streamChat(config(), dummyKey, sampleRequest()).toList()
        assertEquals("Sebagian", candBlocked.filterIsInstance<StreamEvent.TextDelta>().single().text)
        assertEquals(FinishReason.CONTENT_FILTER, (candBlocked.last() as StreamEvent.Completed).finishReason)
        assertEquals(UsageSource.UNAVAILABLE, (candBlocked.last() as StreamEvent.Completed).usage.source)

        // 3. Empty response (HTTP 200, no blockReason, no candidates)
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"candidates":[]}"""))
        val empty = adapter.streamChat(config(), dummyKey, sampleRequest(stream = false)).toList()
        val emptyErr = (empty.single() as StreamEvent.Failed).error
        assertEquals(ProviderErrorCategory.PARSE_ERROR, emptyErr.category)
        assertEquals(200, emptyErr.httpStatus)
        assertEquals("EMPTY_RESPONSE", emptyErr.providerErrorCode)

        // 4. Transport error (timeout -> no HTTP status)
        server.enqueue(MockResponse().setResponseCode(200).setBody("{}").setBodyDelay(2_000, TimeUnit.MILLISECONDS))
        val transport = adapter.streamChat(config(readTimeoutMs = 1_000L), dummyKey, sampleRequest()).toList()
        val transportErr = (transport.single() as StreamEvent.Failed).error
        assertEquals(ProviderErrorCategory.TIMEOUT, transportErr.category)
        assertNull(transportErr.httpStatus)
    }

    @Test
    fun rejectsInvalidModelIdsSystemOnlyMessagesMalformedStreamsAndCrossOriginRedirects() = runBlocking {
        val traversal = adapter.streamChat(config(), dummyKey, sampleRequest(modelId = "../evil?key=abc")).toList()
        assertEquals("INVALID_MODEL_ID", (traversal.single() as StreamEvent.Failed).error.providerErrorCode)

        val systemOnly = adapter.streamChat(
            config(),
            dummyKey,
            sampleRequest(messages = listOf(ChatMessage(MessageRole.SYSTEM, "Only system")))
        ).toList()
        assertEquals("EMPTY_CONTENTS", (systemOnly.single() as StreamEvent.Failed).error.providerErrorCode)

        val noTempCaps = GeminiProviderAdapter.DEFAULT_CAPABILITIES.copy(supportsTemperature = false)
        val noTemp = adapter.streamChat(config(capabilities = noTempCaps), dummyKey, sampleRequest(temperature = 0.5)).toList()
        assertEquals("UNSUPPORTED_CAPABILITY", (noTemp.single() as StreamEvent.Failed).error.providerErrorCode)
        assertEquals(0, server.requestCount)

        // Incomplete stream without finishReason
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("data: {\"candidates\":[{\"index\":0,\"content\":{\"parts\":[{\"text\":\"half\"}]}}]}\n\n")
        )
        val incomplete = adapter.streamChat(config(), dummyKey, sampleRequest()).toList()
        assertEquals("INCOMPLETE_STREAM", (incomplete.last() as StreamEvent.Failed).error.providerErrorCode)

        // Malformed JSON
        server.enqueue(MockResponse().setResponseCode(200).setBody("data: {bad\n\n"))
        val malformed = adapter.streamChat(config(), dummyKey, sampleRequest()).toList()
        assertEquals(ProviderErrorCategory.PARSE_ERROR, (malformed.last() as StreamEvent.Failed).error.category)

        // HTTP 429 with Retry-After and 500
        server.enqueue(
            MockResponse().setResponseCode(429).addHeader("Retry-After", "9").setBody(
                """{"error":{"code":429,"message":"Quota exceeded for $dummyKey","status":"RESOURCE_EXHAUSTED"}}"""
            )
        )
        val rateLimited = adapter.streamChat(config(), dummyKey, sampleRequest()).toList()
        val rateErr = (rateLimited.single() as StreamEvent.Failed).error
        assertEquals(ProviderErrorCategory.RATE_LIMITED, rateErr.category)
        assertEquals(9L, rateErr.retryAfterSeconds)
        assertFalse(rateErr.sanitizedMessage.contains(dummyKey))

        // Cross-origin redirect must never forward x-goog-api-key
        server.enqueue(
            MockResponse().setResponseCode(307).addHeader("Location", otherServer.url("/v1beta/models/x:streamGenerateContent").toString())
        )
        val redirect = adapter.streamChat(config(), dummyKey, sampleRequest()).toList()
        assertEquals("REDIRECT_BLOCKED", (redirect.single() as StreamEvent.Failed).error.providerErrorCode)
        assertEquals(0, otherServer.requestCount)
    }

    @Test
    fun streamCancellationCancelsCleanly() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "text/event-stream")
                .setBody(
                    "data: {\"candidates\":[{\"index\":0,\"content\":{\"parts\":[{\"text\":\"a\"}]}}]}\n\n" +
                        "data: {\"candidates\":[{\"index\":0,\"content\":{\"parts\":[{\"text\":\"b\"}]},\"finishReason\":\"STOP\"}]}\n\n" +
                        " ".repeat(1024)
                )
                .throttleBody(40, 100, TimeUnit.MILLISECONDS)
        )

        var sawText = false
        var cancelled = false
        val job = launch {
            try {
                adapter.streamChat(config(), dummyKey, sampleRequest()).collect { ev ->
                    if (ev is StreamEvent.TextDelta) {
                        sawText = true
                        delay(5_000L)
                    }
                }
            } catch (_: CancellationException) {
                cancelled = true
            }
        }

        val deadline = System.currentTimeMillis() + 5_000L
        while (!sawText && System.currentTimeMillis() < deadline) {
            delay(25L)
        }
        assertTrue(sawText)
        assertNotNull(job)
        job.cancel()
        job.join()
        assertTrue(cancelled)
    }
}
