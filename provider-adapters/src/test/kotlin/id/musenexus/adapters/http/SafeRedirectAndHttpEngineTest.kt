package id.musenexus.adapters.http

import id.musenexus.domain.model.ProviderId
import id.musenexus.domain.provider.AdapterType
import id.musenexus.domain.provider.AuthScheme
import id.musenexus.domain.provider.ProviderCapabilities
import id.musenexus.domain.provider.ProviderConfig
import id.musenexus.domain.provider.ProviderErrorCategory
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SafeRedirectAndHttpEngineTest {

    private lateinit var primaryServer: MockWebServer
    private lateinit var otherServer: MockWebServer

    private val dummyKey = "sk-" + "dummy-redirect-" + "1234567890"

    @Before
    fun setUp() {
        primaryServer = MockWebServer()
        otherServer = MockWebServer()
        primaryServer.start()
        otherServer.start()
    }

    @After
    fun tearDown() {
        primaryServer.shutdown()
        otherServer.shutdown()
    }

    private fun testConfig(
        baseUrl: String = primaryServer.url("/v1").toString().trimEnd('/'),
        readTimeoutMs: Long = 5_000L
    ): ProviderConfig = ProviderConfig(
        id = ProviderId("openai-test"),
        displayName = "Test Provider",
        adapterType = AdapterType.OPENAI,
        baseUrl = baseUrl,
        authScheme = AuthScheme.BEARER_TOKEN,
        allowCleartextLocal = true,
        connectTimeoutMs = 2_000L,
        readTimeoutMs = readTimeoutMs,
        declaredCapabilities = ProviderCapabilities(
            supportsStreaming = true,
            supportsSystemPrompt = true,
            supportsModelListing = true,
            supportsToolCalling = false,
            supportsVisionInput = false,
            reportsUsageMetadata = true,
            supportsReasoningTokens = false,
            supportsTemperature = true
        )
    )

    @Test
    fun sameHostRedirectsWorkForGet302AndPost307AndKeepAuthHeader() = runBlocking {
        primaryServer.enqueue(
            MockResponse().setResponseCode(302).addHeader("Location", "/v1/models-final")
        )
        primaryServer.enqueue(
            MockResponse().setResponseCode(200).setBody("""{"ok":true}""")
        )

        val logs = mutableListOf<String>()
        val client = ProviderHttpClient(
            config = HttpEngineConfig(
                diagnosticLogger = DiagnosticLogger { _, msg -> logs.add(msg) }
            )
        )
        val cfg = testConfig()

        val getResult = client.executeJson(
            providerConfig = cfg,
            method = "GET",
            url = "${cfg.baseUrl}/models",
            secretChars = dummyKey.toCharArray()
        )
        assertTrue(getResult is HttpCallResult.Success)
        assertEquals("Bearer $dummyKey", primaryServer.takeRequest().getHeader("Authorization"))
        val redirectedGet = primaryServer.takeRequest()
        assertEquals("/v1/models-final", redirectedGet.path)
        assertEquals("Bearer $dummyKey", redirectedGet.getHeader("Authorization"))
        assertTrue(logs.none { it.contains(dummyKey) })

        // Same-host 307 preserves POST method and body
        primaryServer.enqueue(
            MockResponse().setResponseCode(307).addHeader("Location", "/v1/chat-final")
        )
        primaryServer.enqueue(
            MockResponse().setResponseCode(200).setBody("""{"done":true}""")
        )

        val postResult = client.executeJson(
            providerConfig = cfg,
            method = "POST",
            url = "${cfg.baseUrl}/chat/completions",
            secretChars = dummyKey.toCharArray(),
            jsonBody = """{"hello":"world"}"""
        )
        assertTrue(postResult is HttpCallResult.Success)
        primaryServer.takeRequest()
        val redirectedPost = primaryServer.takeRequest()
        assertEquals("POST", redirectedPost.method)
        assertEquals("""{"hello":"world"}""", redirectedPost.body.readUtf8())
        assertEquals("Bearer $dummyKey", redirectedPost.getHeader("Authorization"))
    }

    @Test
    fun crossOriginRedirectIsBlockedAndNeverSendsApiKey() = runBlocking {
        val otherTarget = otherServer.url("/steal").toString()
        primaryServer.enqueue(
            MockResponse().setResponseCode(302).addHeader("Location", otherTarget)
        )
        otherServer.enqueue(MockResponse().setResponseCode(200).setBody("should-not-hit"))

        val client = ProviderHttpClient()
        val cfg = testConfig()
        val result = client.executeJson(
            providerConfig = cfg,
            method = "GET",
            url = "${cfg.baseUrl}/models",
            secretChars = dummyKey.toCharArray()
        )

        assertTrue(result is HttpCallResult.Failure)
        val error = (result as HttpCallResult.Failure).error
        assertEquals("REDIRECT_BLOCKED", error.providerErrorCode)
        assertFalse(error.sanitizedMessage.contains(dummyKey))
        assertEquals(0, otherServer.requestCount)
    }

    @Test
    fun redirectPolicyStripsAuthAndBlocksDowngradeAndAllowsOnlySafeRules() {
        val origin = "https://api.openai.com/v1/models".toHttpUrl()
        val downgrade = SafeRedirectPolicy.evaluate(
            originUrl = origin,
            currentUrl = origin,
            statusCode = 302,
            locationHeader = "http://api.openai.com/v1/models",
            method = "GET",
            allowCleartextLocal = true,
            allowedRedirectHosts = emptySet()
        )
        assertTrue(downgrade is RedirectDecision.Block)

        val allowlisted = SafeRedirectPolicy.evaluate(
            originUrl = origin,
            currentUrl = origin,
            statusCode = 302,
            locationHeader = "https://cdn.example.com/models.json",
            method = "GET",
            allowCleartextLocal = false,
            allowedRedirectHosts = setOf("cdn.example.com")
        )
        assertTrue(allowlisted is RedirectDecision.Follow)
        assertFalse((allowlisted as RedirectDecision.Follow).includeAuthHeaders)

        val post302 = SafeRedirectPolicy.evaluate(
            originUrl = origin,
            currentUrl = origin,
            statusCode = 302,
            locationHeader = "https://api.openai.com/v1/other",
            method = "POST",
            allowCleartextLocal = false,
            allowedRedirectHosts = emptySet()
        )
        assertTrue(post302 is RedirectDecision.Block)

        val querySecret = SafeRedirectPolicy.evaluate(
            originUrl = origin,
            currentUrl = origin,
            statusCode = 302,
            locationHeader = "https://api.openai.com/v1/models?key=oops",
            method = "GET",
            allowCleartextLocal = false,
            allowedRedirectHosts = emptySet()
        )
        assertTrue(querySecret is RedirectDecision.Block)
    }

    @Test
    fun requestAndResponseSizeLimitsAndQuerySecretRejectionEnforced() = runBlocking {
        val client = ProviderHttpClient(
            config = HttpEngineConfig(
                maxRequestBytes = 32,
                maxResponseBytes = 32
            )
        )
        val cfg = testConfig()

        val reqTooBig = client.executeJson(
            providerConfig = cfg,
            method = "POST",
            url = "${cfg.baseUrl}/chat/completions",
            secretChars = dummyKey.toCharArray(),
            jsonBody = "x".repeat(64)
        )
        assertTrue(reqTooBig is HttpCallResult.Failure)
        assertEquals("PAYLOAD_TOO_LARGE", (reqTooBig as HttpCallResult.Failure).error.providerErrorCode)
        assertEquals(0, primaryServer.requestCount)

        val queryKeyRejected = client.executeJson(
            providerConfig = cfg,
            method = "GET",
            url = "${cfg.baseUrl}/models?key=$dummyKey",
            secretChars = dummyKey.toCharArray()
        )
        assertTrue(queryKeyRejected is HttpCallResult.Failure)
        assertEquals(0, primaryServer.requestCount)

        primaryServer.enqueue(MockResponse().setResponseCode(200).setBody("y".repeat(64)))
        val resTooBig = client.executeJson(
            providerConfig = cfg,
            method = "GET",
            url = "${cfg.baseUrl}/models",
            secretChars = dummyKey.toCharArray()
        )
        assertTrue(resTooBig is HttpCallResult.Failure)
        assertEquals("PAYLOAD_TOO_LARGE", (resTooBig as HttpCallResult.Failure).error.providerErrorCode)
    }

    @Test
    fun timeoutAndRetryAfterAndRedactionAreNormalizedProperly() = runBlocking {
        primaryServer.enqueue(
            MockResponse().setResponseCode(200).setBody("{}").setBodyDelay(2_500, TimeUnit.MILLISECONDS)
        )
        val client = ProviderHttpClient()
        val cfg = testConfig(readTimeoutMs = 1_000L)

        val timeoutResult = client.executeJson(
            providerConfig = cfg,
            method = "GET",
            url = "${cfg.baseUrl}/models",
            secretChars = dummyKey.toCharArray()
        )
        assertTrue(timeoutResult is HttpCallResult.Failure)
        val timeoutError = (timeoutResult as HttpCallResult.Failure).error
        assertEquals(ProviderErrorCategory.TIMEOUT, timeoutError.category)
        assertTrue(timeoutError.retryable)

        assertEquals(42L, NetworkErrorNormalizer.parseRetryAfterSeconds("42"))
        assertEquals(0L, NetworkErrorNormalizer.parseRetryAfterSeconds("-5"))
        assertNull(NetworkErrorNormalizer.parseRetryAfterSeconds("invalid"))

        val redacted = NetworkErrorNormalizer.sanitizeText(
            "Invalid key $dummyKey in header Authorization: Bearer $dummyKey",
            activeSecrets = listOf(dummyKey)
        )
        assertFalse(redacted.contains(dummyKey))
        assertTrue(redacted.contains("[REDACTED]"))
    }

    @Test
    fun coroutineCancellationCancelsInFlightStreamCleanly() = runBlocking {
        primaryServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "text/event-stream")
                .setBody("data: {\"partial\":true}\n\n" + " ".repeat(2048))
                .throttleBody(25, 100, TimeUnit.MILLISECONDS)
        )

        val client = ProviderHttpClient()
        val cfg = testConfig(readTimeoutMs = 10_000L)
        val gotFirstEvent = AtomicBoolean(false)

        val job = async {
            client.withStream(
                providerConfig = cfg,
                method = "POST",
                url = "${cfg.baseUrl}/chat/completions",
                secretChars = dummyKey.toCharArray(),
                jsonBody = "{}"
            ) { open ->
                SseParser.parse(open.source) {
                    gotFirstEvent.set(true)
                    delay(10_000L)
                    true
                }
            }
        }

        val deadline = System.currentTimeMillis() + 3_000L
        while (!gotFirstEvent.get() && System.currentTimeMillis() < deadline) {
            delay(20L)
        }
        assertTrue("Expected stream to deliver first event before cancellation", gotFirstEvent.get())
        job.cancel()

        val cancelled = try {
            job.await()
            false
        } catch (_: CancellationException) {
            true
        }
        assertTrue(cancelled)
    }
}
