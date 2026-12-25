package id.musenexus.adapters.openai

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
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.delay
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class OpenAiProviderAdapterTest {

    private lateinit var server: MockWebServer
    private lateinit var otherServer: MockWebServer
    private lateinit var adapter: OpenAiProviderAdapter

    private val dummyKey = "sk-" + "openai-mock-" + "0987654321abcdef"

    @Before
    fun setUp() {
        server = MockWebServer()
        otherServer = MockWebServer()
        server.start()
        otherServer.start()
        adapter = OpenAiProviderAdapter()
    }

    @After
    fun tearDown() {
        server.shutdown()
        otherServer.shutdown()
    }

    private fun config(
        capabilities: ProviderCapabilities = OpenAiProviderAdapter.DEFAULT_CAPABILITIES,
        adapterType: AdapterType = AdapterType.OPENAI,
        readTimeoutMs: Long = 5_000L
    ): ProviderConfig = ProviderConfig(
        id = ProviderId("openai"),
        displayName = "OpenAI Mock",
        adapterType = adapterType,
        baseUrl = server.url("/v1").toString().trimEnd('/'),
        authScheme = AuthScheme.BEARER_TOKEN,
        allowCleartextLocal = true,
        connectTimeoutMs = 2_000L,
        readTimeoutMs = readTimeoutMs,
        declaredCapabilities = capabilities
    )

    private fun sampleRequest(
        stream: Boolean = true,
        temperature: Double? = 0.3,
        maxOutputTokens: Int? = 128,
        systemPrompt: String? = "Be concise."
    ): GenerationRequest = GenerationRequest(
        idempotencyKey = IdempotencyKey("idem-openai-1"),
        modelId = ModelId("gpt-test-model"),
        messages = listOf(ChatMessage(MessageRole.USER, "Halo")),
        systemPrompt = systemPrompt,
        temperature = temperature,
        maxOutputTokens = maxOutputTokens,
        stream = stream
    )

    @Test
    fun testConnectionSuccess401AndTimeoutAndNoKeyInUrl() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"object":"list","has_more":true,"last_id":"m1","data":[{"id":"m1","object":"model"}]}"""
            )
        )
        val ok = adapter.testConnection(config(), dummyKey)
        assertTrue(ok is ConnectionTestResult.Success)
        // has_more=true means total catalog count is unknown -> must be null (honest)
        assertNull((ok as ConnectionTestResult.Success).availableModelsCount)

        val recorded = server.takeRequest()
        assertEquals("GET", recorded.method)
        assertTrue(recorded.path!!.startsWith("/v1/models?limit=1"))
        assertEquals("Bearer $dummyKey", recorded.getHeader("Authorization"))
        assertFalse(recorded.path!!.contains(dummyKey))

        server.enqueue(
            MockResponse().setResponseCode(401).setBody(
                """{"error":{"message":"Incorrect API key provided: $dummyKey","type":"invalid_request_error","code":"invalid_api_key"}}"""
            )
        )
        val unauth = adapter.testConnection(config(), dummyKey)
        assertTrue(unauth is ConnectionTestResult.Failure)
        val unauthError = (unauth as ConnectionTestResult.Failure).error
        assertEquals(ProviderErrorCategory.AUTHENTICATION, unauthError.category)
        assertEquals(401, unauthError.httpStatus)
        assertFalse(unauthError.sanitizedMessage.contains(dummyKey))
        assertTrue(unauthError.sanitizedMessage.contains("[REDACTED]"))

        server.enqueue(MockResponse().setResponseCode(200).setBody("{}").setBodyDelay(2_000, TimeUnit.MILLISECONDS))
        val timeout = adapter.testConnection(config(readTimeoutMs = 1_000L), dummyKey)
        assertTrue(timeout is ConnectionTestResult.Failure)
        assertEquals(ProviderErrorCategory.TIMEOUT, (timeout as ConnectionTestResult.Failure).error.category)
    }

    @Test
    fun listModelsSupportsCursorPaginationAndDoesNotFabricateCapabilities() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"object":"list","has_more":true,"last_id":"m1","data":[{"id":"m1","owned_by":"openai"}]}"""
            )
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"object":"list","has_more":false,"last_id":"m2","data":[{"id":"m2","owned_by":"openai"}]}"""
            )
        )

        val result = adapter.listModels(config(), dummyKey)
        assertTrue(result.isSuccess)
        val models = result.getOrThrow()
        assertEquals(listOf("m1", "m2"), models.map { it.id.value })
        assertTrue(models.all { it.contextWindowTokens == null && it.capabilitiesOverride == null })
        assertEquals("/v1/models", server.takeRequest().path)
        assertEquals("/v1/models?after=m1", server.takeRequest().path)
    }

    @Test
    fun streamChatEmitsStartedDeltasUsageAndCompletedWithOfficialPayload() = runBlocking {
        val sse = ": keep-alive\r\n\r\n" +
            "data: {\"id\":\"chatcmpl-1\",\"choices\":[{\"index\":0,\"delta\":{\"role\":\"assistant\",\"content\":\"\"},\"finish_reason\":null}]}\r\n\r\n" +
            "data: {\"id\":\"chatcmpl-1\",\"choices\":[{\"index\":0,\"delta\":{\"content\":\"Halo \"},\"finish_reason\":null}]}\r\n\r\n" +
            "data: {\"id\":\"chatcmpl-1\",\"choices\":[{\"index\":0,\"delta\":{\"content\":\"dunia!\"},\"finish_reason\":\"stop\"}]}\r\n\r\n" +
            "data: {\"id\":\"chatcmpl-1\",\"choices\":[],\"usage\":{\"prompt_tokens\":12,\"completion_tokens\":4,\"total_tokens\":16}}\r\n\r\n" +
            "data: [DONE]\r\n\r\n"

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "text/event-stream")
                .setHeader("x-request-id", "req-openai-abc")
                .setBody(sse)
                .throttleBody(7, 1, TimeUnit.MILLISECONDS)
        )

        val events = adapter.streamChat(config(), dummyKey, sampleRequest()).toList()
        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertEquals("/v1/chat/completions", req.path)
        assertEquals("Bearer $dummyKey", req.getHeader("Authorization"))

        val body = req.body.readUtf8()
        assertTrue(body.contains("\"max_completion_tokens\":128"))
        assertFalse(body.contains("\"max_tokens\""))
        assertTrue(body.contains("\"stream_options\":{\"include_usage\":true}"))
        assertTrue(body.contains("\"role\":\"system\""))
        assertTrue(body.contains("\"temperature\":0.3"))

        assertEquals(StreamEvent.Started("req-openai-abc"), events.first())
        val text = events.filterIsInstance<StreamEvent.TextDelta>().joinToString("") { it.text }
        assertEquals("Halo dunia!", text)
        val usageEvent = events.filterIsInstance<StreamEvent.UsageReported>().single()
        assertEquals(16, usageEvent.usage.totalTokens)
        assertEquals(UsageSource.REPORTED_BY_PROVIDER, usageEvent.usage.source)
        val completed = events.last() as StreamEvent.Completed
        assertEquals(FinishReason.STOP, completed.finishReason)
        assertEquals(16, completed.usage.totalTokens)
    }

    @Test
    fun streamChatWithoutUsageReturnsUnavailableInsteadOfZero() = runBlocking {
        val sse = "data: {\"id\":\"c2\",\"choices\":[{\"index\":0,\"delta\":{\"content\":\"Hi\"},\"finish_reason\":\"length\"}]}\n\n" +
            "data: [DONE]\n\n"
        server.enqueue(MockResponse().setResponseCode(200).setBody(sse))

        val events = adapter.streamChat(config(), dummyKey, sampleRequest()).toList()
        val completed = events.last() as StreamEvent.Completed
        assertEquals(FinishReason.LENGTH, completed.finishReason)
        assertEquals(UsageSource.UNAVAILABLE, completed.usage.source)
        assertNull(completed.usage.inputTokens)
        assertNull(completed.usage.outputTokens)
        assertNull(completed.usage.totalTokens)
    }

    @Test
    fun streamChatNonStreamingRefusalAndMalformedAndIncompleteStreamsHandled() = runBlocking {
        // Non-streaming success
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"id":"ns-1","choices":[{"index":0,"message":{"role":"assistant","content":"OK"},"finish_reason":"stop"}],"usage":{"prompt_tokens":5,"completion_tokens":1,"total_tokens":6}}"""
            )
        )
        val nsEvents = adapter.streamChat(config(), dummyKey, sampleRequest(stream = false)).toList()
        val nsBody = server.takeRequest().body.readUtf8()
        assertFalse(nsBody.contains("stream_options"))
        assertEquals("OK", nsEvents.filterIsInstance<StreamEvent.TextDelta>().single().text)
        assertEquals(FinishReason.STOP, (nsEvents.last() as StreamEvent.Completed).finishReason)

        // Malformed JSON SSE chunk
        server.enqueue(MockResponse().setResponseCode(200).setBody("data: {not-json}\n\n"))
        val badEvents = adapter.streamChat(config(), dummyKey, sampleRequest()).toList()
        assertEquals(ProviderErrorCategory.PARSE_ERROR, (badEvents.last() as StreamEvent.Failed).error.category)

        // Empty stream
        server.enqueue(MockResponse().setResponseCode(200).setBody(""))
        val emptyEvents = adapter.streamChat(config(), dummyKey, sampleRequest()).toList()
        assertEquals("EMPTY_RESPONSE", (emptyEvents.last() as StreamEvent.Failed).error.providerErrorCode)

        // Incomplete stream (no [DONE] and no finish_reason)
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("data: {\"choices\":[{\"index\":0,\"delta\":{\"content\":\"cut\"},\"finish_reason\":null}]}\n\n")
        )
        val incompleteEvents = adapter.streamChat(config(), dummyKey, sampleRequest()).toList()
        assertEquals("INCOMPLETE_STREAM", (incompleteEvents.last() as StreamEvent.Failed).error.providerErrorCode)

        // Refusal with content_filter
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                "data: {\"choices\":[{\"index\":0,\"delta\":{\"refusal\":\"Maaf, tidak dapat dibantu.\"},\"finish_reason\":\"content_filter\"}]}\n\n" +
                    "data: [DONE]\n\n"
            )
        )
        val refusalEvents = adapter.streamChat(config(), dummyKey, sampleRequest()).toList()
        assertEquals(FinishReason.CONTENT_FILTER, (refusalEvents.last() as StreamEvent.Completed).finishReason)
    }

    @Test
    fun streamChatRejectsUnsupportedCapabilitiesAndAdapterMismatchBeforeHttpCall() = runBlocking {
        val noTempCaps = OpenAiProviderAdapter.DEFAULT_CAPABILITIES.copy(supportsTemperature = false)
        val tempEvents = adapter.streamChat(config(capabilities = noTempCaps), dummyKey, sampleRequest(temperature = 0.7)).toList()
        assertEquals("UNSUPPORTED_CAPABILITY", (tempEvents.single() as StreamEvent.Failed).error.providerErrorCode)

        val noStreamCaps = OpenAiProviderAdapter.DEFAULT_CAPABILITIES.copy(supportsStreaming = false)
        val streamEvents = adapter.streamChat(config(capabilities = noStreamCaps), dummyKey, sampleRequest(stream = true)).toList()
        assertEquals("UNSUPPORTED_CAPABILITY", (streamEvents.single() as StreamEvent.Failed).error.providerErrorCode)

        val noSysCaps = OpenAiProviderAdapter.DEFAULT_CAPABILITIES.copy(supportsSystemPrompt = false)
        val sysEvents = adapter.streamChat(config(capabilities = noSysCaps), dummyKey, sampleRequest(systemPrompt = "Rules")).toList()
        assertEquals("UNSUPPORTED_CAPABILITY", (sysEvents.single() as StreamEvent.Failed).error.providerErrorCode)

        val mismatch = adapter.streamChat(config(adapterType = AdapterType.GEMINI), dummyKey, sampleRequest()).toList()
        assertEquals("ADAPTER_MISMATCH", (mismatch.single() as StreamEvent.Failed).error.providerErrorCode)

        assertEquals(0, server.requestCount)
    }

    @Test
    fun httpErrorsAndContextExceededAndCrossOriginRedirectAreNormalizedSafely() = runBlocking {
        val cases = listOf(
            Triple(400, """{"error":{"message":"Bad param","code":"invalid_param"}}""", ProviderErrorCategory.INVALID_REQUEST),
            Triple(400, """{"error":{"message":"Too long","code":"context_length_exceeded"}}""", ProviderErrorCategory.CONTEXT_EXCEEDED),
            Triple(401, """{"error":{"message":"Bad key $dummyKey"}}""", ProviderErrorCategory.AUTHENTICATION),
            Triple(403, """{"error":{"message":"Forbidden"}}""", ProviderErrorCategory.AUTHORIZATION),
            Triple(404, """{"error":{"message":"Model not found"}}""", ProviderErrorCategory.MODEL_NOT_FOUND),
            Triple(429, """{"error":{"message":"Rate limit"}}""", ProviderErrorCategory.RATE_LIMITED),
            Triple(500, """{"error":{"message":"Server boom"}}""", ProviderErrorCategory.SERVER_ERROR)
        )

        for ((status, body, expectedCategory) in cases) {
            val response = MockResponse().setResponseCode(status).setBody(body)
            if (status == 429) response.addHeader("Retry-After", "17")
            server.enqueue(response)

            val events = adapter.streamChat(config(), dummyKey, sampleRequest()).toList()
            val error = (events.single() as StreamEvent.Failed).error
            assertEquals("Status $status", expectedCategory, error.category)
            assertEquals(status, error.httpStatus)
            assertFalse("Key leaked for status $status", error.sanitizedMessage.contains(dummyKey))
            if (status == 429) {
                assertEquals(17L, error.retryAfterSeconds)
                assertTrue(error.retryable)
            }
        }

        // Invalid JSON on 200 non-streaming
        server.enqueue(MockResponse().setResponseCode(200).setBody("not-json"))
        val badJson = adapter.streamChat(config(), dummyKey, sampleRequest(stream = false)).toList()
        assertEquals(ProviderErrorCategory.PARSE_ERROR, (badJson.single() as StreamEvent.Failed).error.category)

        // Cross-origin redirect must not forward Bearer token
        server.enqueue(
            MockResponse().setResponseCode(302).addHeader("Location", otherServer.url("/v1/chat/completions").toString())
        )
        val redirectEvents = adapter.streamChat(config(), dummyKey, sampleRequest()).toList()
        assertEquals("REDIRECT_BLOCKED", (redirectEvents.single() as StreamEvent.Failed).error.providerErrorCode)
        assertEquals(0, otherServer.requestCount)
    }

    @Test
    fun streamCancellationStopsCollectionWithoutUnhandledFailure() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "text/event-stream")
                .setBody(
                    "data: {\"choices\":[{\"index\":0,\"delta\":{\"content\":\"one\"},\"finish_reason\":null}]}\n\n" +
                        "data: {\"choices\":[{\"index\":0,\"delta\":{\"content\":\"two\"},\"finish_reason\":null}]}\n\n" +
                        " ".repeat(1024)
                )
                .throttleBody(40, 100, TimeUnit.MILLISECONDS)
        )

        var receivedFirst = false
        var wasCancelled = false
        val job = launch {
            try {
                adapter.streamChat(config(), dummyKey, sampleRequest()).collect { event ->
                    if (event is StreamEvent.TextDelta) {
                        receivedFirst = true
                        delay(5_000L)
                    }
                }
            } catch (_: CancellationException) {
                wasCancelled = true
            }
        }

        val deadline = System.currentTimeMillis() + 5_000L
        while (!receivedFirst && System.currentTimeMillis() < deadline) {
            delay(25L)
        }
        assertTrue(receivedFirst)
        job.cancel()
        job.join()
        assertTrue(wasCancelled)
    }
}
