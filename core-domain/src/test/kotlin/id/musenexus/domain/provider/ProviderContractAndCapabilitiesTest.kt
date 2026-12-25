package id.musenexus.domain.provider

import id.musenexus.domain.model.ChatMessage
import id.musenexus.domain.model.CredentialRef
import id.musenexus.domain.model.FinishReason
import id.musenexus.domain.model.IdempotencyKey
import id.musenexus.domain.model.MessageRole
import id.musenexus.domain.model.ModelId
import id.musenexus.domain.model.ProviderId
import id.musenexus.domain.model.TokenUsage
import id.musenexus.domain.model.UsageSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderContractAndCapabilitiesTest {

    private val baseCapabilities = ProviderCapabilities(
        supportsStreaming = true,
        supportsSystemPrompt = true,
        supportsModelListing = true,
        supportsToolCalling = false,
        supportsVisionInput = false,
        reportsUsageMetadata = true,
        supportsReasoningTokens = false,
        supportsTemperature = true,
        maxContextTokensKnown = 128_000
    )

    @Test
    fun providerConfigValidatesUrlAuthSchemeAndTimeouts() {
        val valid = ProviderConfig(
            id = ProviderId("openai"),
            displayName = "OpenAI Official",
            adapterType = AdapterType.OPENAI,
            baseUrl = "https://api.openai.com/v1",
            authScheme = AuthScheme.BEARER_TOKEN,
            credentialRef = null,
            declaredCapabilities = baseCapabilities
        )
        assertTrue(valid.needsApiKey)

        val withKeyRef = valid.copy(credentialRef = CredentialRef("openai_key_1"))
        assertFalse(withKeyRef.needsApiKey)

        val localOllama = ProviderConfig(
            id = ProviderId("ollama"),
            displayName = "Ollama LAN",
            adapterType = AdapterType.OLLAMA,
            baseUrl = "http://192.168.1.10:11434",
            authScheme = AuthScheme.NONE_LOCAL,
            credentialRef = null,
            allowCleartextLocal = true,
            declaredCapabilities = ProviderCapabilities.CONSERVATIVE_DEFAULT
        )
        assertFalse(localOllama.needsApiKey)

        assertThrowsIllegalArg { valid.copy(baseUrl = "http://api.openai.com/v1", allowCleartextLocal = true) }
        assertThrowsIllegalArg { valid.copy(baseUrl = "https://user:pass@api.openai.com/v1") }
        assertThrowsIllegalArg { valid.copy(baseUrl = "https://api.openai.com/v1?key=secret") }
        assertThrowsIllegalArg { valid.copy(authScheme = AuthScheme.CUSTOM_HEADER, customAuthHeaderName = null) }
        assertThrowsIllegalArg { valid.copy(authScheme = AuthScheme.CUSTOM_HEADER, customAuthHeaderName = "Bad Header\r\n") }
        assertThrowsIllegalArg { valid.copy(authScheme = AuthScheme.BEARER_TOKEN, customAuthHeaderName = "X-Custom") }
        assertThrowsIllegalArg { valid.copy(connectTimeoutMs = 500L) }
        assertThrowsIllegalArg { valid.copy(readTimeoutMs = 400_000L) }
    }

    @Test
    fun capabilityRegistryRegistersResolvesOverridesAndPreventsDuplicateUnlessReplaced() {
        val registry = ProviderCapabilityRegistry()
        val entry = AdapterCapabilityEntry(
            adapterType = AdapterType.OPENAI,
            displayName = "OpenAI GPT",
            qualificationStatus = CapabilityQualificationStatus.UNQUALIFIED,
            defaultCapabilities = baseCapabilities
        )
        registry.register(entry)
        assertEquals(entry, registry.get(AdapterType.OPENAI))
        assertEquals(1, registry.listAll().size)

        assertThrowsIllegalArg { registry.register(entry) }

        val updated = entry.copy(qualificationStatus = CapabilityQualificationStatus.MOCK_CONFORMANT)
        registry.registerOrReplace(updated)
        assertEquals(CapabilityQualificationStatus.MOCK_CONFORMANT, registry.get(AdapterType.OPENAI)?.qualificationStatus)

        val config = ProviderConfig(
            id = ProviderId("openai"),
            displayName = "OpenAI",
            adapterType = AdapterType.OPENAI,
            baseUrl = "https://api.openai.com/v1",
            authScheme = AuthScheme.BEARER_TOKEN,
            declaredCapabilities = baseCapabilities
        )
        val restrictedModel = ModelInfo(
            id = ModelId("reasoning-mini"),
            displayName = "Reasoning Mini",
            contextWindowTokens = 64_000,
            capabilitiesOverride = baseCapabilities.copy(
                supportsStreaming = true,
                supportsTemperature = false,
                supportsVisionInput = true, // provider has false -> must stay false
                maxContextTokensKnown = 64_000
            )
        )

        val effective = registry.resolveEffectiveCapabilities(config, restrictedModel)
        assertTrue(effective.supportsStreaming)
        assertFalse(effective.supportsTemperature)
        assertFalse(effective.supportsVisionInput)
        assertEquals(64_000, effective.maxContextTokensKnown)
    }

    @Test
    fun requestValidationFlagsUnsupportedCapabilitiesExplicitly() {
        val registry = ProviderCapabilityRegistry()
        val limitedCaps = ProviderCapabilities.CONSERVATIVE_DEFAULT.copy(
            supportsStreaming = false,
            supportsSystemPrompt = false,
            supportsTemperature = false
        )
        val request = GenerationRequest(
            idempotencyKey = IdempotencyKey("idem-1"),
            modelId = ModelId("m1"),
            messages = listOf(ChatMessage(MessageRole.USER, "Halo")),
            systemPrompt = "Kamu asisten.",
            temperature = 0.5,
            stream = true
        )

        val result = registry.validateRequest(limitedCaps, request)
        assertTrue(result is RequestValidationResult.Unsupported)
        val reasons = (result as RequestValidationResult.Unsupported).reasons
        assertTrue(CapabilityMismatch.STREAMING_NOT_SUPPORTED in reasons)
        assertTrue(CapabilityMismatch.SYSTEM_PROMPT_NOT_SUPPORTED in reasons)
        assertTrue(CapabilityMismatch.TEMPERATURE_NOT_SUPPORTED in reasons)

        val validResult = registry.validateRequest(baseCapabilities, request)
        assertEquals(RequestValidationResult.Valid, validResult)
    }

    @Test
    fun providerAdapterContractSupportsStreamEventsAndConnectionResults() = runTest {
        val fakeAdapter = object : ProviderAdapter {
            override val adapterType: AdapterType = AdapterType.OPENAI
            override val authScheme: AuthScheme = AuthScheme.BEARER_TOKEN
            override val defaultCapabilities: ProviderCapabilities = baseCapabilities

            override suspend fun testConnection(config: ProviderConfig, apiKey: String?): ConnectionTestResult {
                return if (apiKey.isNullOrBlank()) {
                    ConnectionTestResult.Failure(
                        NormalizedProviderError(
                            category = ProviderErrorCategory.AUTHENTICATION,
                            httpStatus = 401,
                            sanitizedMessage = "API key kosong",
                            retryable = false,
                            recoveryHint = "Tambahkan API key di Vault."
                        )
                    )
                } else {
                    ConnectionTestResult.Success(latencyMs = 120L, availableModelsCount = 2, message = "OK")
                }
            }

            override suspend fun listModels(config: ProviderConfig, apiKey: String?): Result<List<ModelInfo>> =
                Result.success(listOf(ModelInfo(ModelId("gpt-test"), "GPT Test", 32_000)))

            override fun streamChat(
                config: ProviderConfig,
                apiKey: String?,
                request: GenerationRequest
            ): Flow<StreamEvent> = flowOf(
                StreamEvent.Started("req-1"),
                StreamEvent.TextDelta("Halo "),
                StreamEvent.TextDelta("dunia"),
                StreamEvent.Completed(FinishReason.STOP, TokenUsage.unavailable())
            )
        }

        val config = ProviderConfig(
            id = ProviderId("openai"),
            displayName = "OpenAI",
            adapterType = AdapterType.OPENAI,
            baseUrl = "https://api.openai.com/v1",
            authScheme = AuthScheme.BEARER_TOKEN,
            declaredCapabilities = baseCapabilities
        )

        val failConn = fakeAdapter.testConnection(config, null)
        assertTrue(failConn is ConnectionTestResult.Failure)

        val okConn = fakeAdapter.testConnection(config, "dummy-test-token")
        assertTrue(okConn is ConnectionTestResult.Success)

        val events = fakeAdapter.streamChat(
            config,
            "dummy-test-token",
            GenerationRequest(
                idempotencyKey = IdempotencyKey("idem-stream"),
                modelId = ModelId("gpt-test"),
                messages = listOf(ChatMessage(MessageRole.USER, "Test"))
            )
        ).toList()

        assertEquals(4, events.size)
        val completed = events.last() as StreamEvent.Completed
        assertEquals(UsageSource.UNAVAILABLE, completed.usage.source)
    }

    @Test
    fun normalizedProviderErrorValidatesHttpStatusAndRetryAfterBounds() {
        assertThrowsIllegalArg {
            NormalizedProviderError(
                category = ProviderErrorCategory.SERVER_ERROR,
                httpStatus = 99,
                sanitizedMessage = "Bad status",
                retryable = true,
                recoveryHint = "Coba lagi."
            )
        }
        assertThrowsIllegalArg {
            NormalizedProviderError(
                category = ProviderErrorCategory.RATE_LIMITED,
                httpStatus = 429,
                sanitizedMessage = "Rate limited",
                retryable = true,
                retryAfterSeconds = -1L,
                recoveryHint = "Tunggu sebentar."
            )
        }
        assertThrowsIllegalArg {
            NormalizedProviderError(
                category = ProviderErrorCategory.UNKNOWN,
                sanitizedMessage = " ",
                retryable = false,
                recoveryHint = "Cek log."
            )
        }
    }

    private fun assertThrowsIllegalArg(block: () -> Unit) {
        try {
            block()
            throw AssertionError("Expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }
}
