package id.musenexus.adapters

import id.musenexus.adapters.openai.OpenAiProviderAdapter
import id.musenexus.domain.model.ChatMessage
import id.musenexus.domain.model.CredentialRef
import id.musenexus.domain.model.FinishReason
import id.musenexus.domain.model.IdempotencyKey
import id.musenexus.domain.model.MessageRole
import id.musenexus.domain.model.ModelId
import id.musenexus.domain.provider.AdapterType
import id.musenexus.domain.provider.AuthScheme
import id.musenexus.domain.provider.CapabilityQualificationStatus
import id.musenexus.domain.provider.ConnectionTestResult
import id.musenexus.domain.provider.GenerationRequest
import id.musenexus.domain.provider.ModelInfo
import id.musenexus.domain.provider.ProviderConfig
import id.musenexus.domain.provider.ProviderErrorCategory
import id.musenexus.domain.provider.StreamEvent
import id.musenexus.domain.security.SecretNotFoundException
import id.musenexus.domain.security.SecretVault
import id.musenexus.domain.security.VaultOperationException
import kotlinx.coroutines.flow.toList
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

class ProviderRegistryAndVaultTest {

    private lateinit var server: MockWebServer
    private val dummyKey = "sk-" + "vault-test-" + "abcdef1234567890"

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun registryEnforcesUniqueIdsHonestQualificationNonDestructiveMergeAndUnknownModelConservatism() {
        val registry = DefaultProviderRegistryFactory.create()
        assertEquals(2, registry.listAll().size)
        assertEquals(
            CapabilityQualificationStatus.UNQUALIFIED,
            registry.get(DefaultProviderRegistryFactory.OPENAI_PROVIDER_ID)!!.qualificationStatus
        )
        assertEquals(
            CapabilityQualificationStatus.UNQUALIFIED,
            registry.get(DefaultProviderRegistryFactory.GEMINI_PROVIDER_ID)!!.qualificationStatus
        )

        // Duplicate provider ID must fail
        val duplicateFailed = try {
            registry.register(
                providerId = DefaultProviderRegistryFactory.OPENAI_PROVIDER_ID,
                adapter = OpenAiProviderAdapter(),
                displayName = "Duplicate"
            )
            false
        } catch (_: IllegalArgumentException) {
            true
        }
        assertTrue(duplicateFailed)

        // Non-destructive model discovery merge preserves existing models and explicit overrides
        val customOverride = OpenAiProviderAdapter.DEFAULT_CAPABILITIES.copy(supportsTemperature = false)
        val initialModel = ModelInfo(
            id = ModelId("pinned-model"),
            displayName = "Pinned Model",
            contextWindowTokens = 64_000,
            capabilitiesOverride = customOverride
        )
        registry.mergeDiscoveredModels(DefaultProviderRegistryFactory.OPENAI_PROVIDER_ID, listOf(initialModel))

        val discovery = registry.mergeDiscoveredModels(
            DefaultProviderRegistryFactory.OPENAI_PROVIDER_ID,
            listOf(
                ModelInfo(ModelId("pinned-model"), "Pinned Model", contextWindowTokens = null, capabilitiesOverride = null),
                ModelInfo(ModelId("discovered-new"), "Discovered New", contextWindowTokens = null, capabilitiesOverride = null)
            )
        )
        assertEquals(1, discovery.addedCount)
        assertEquals(0, discovery.retainedCount)
        assertEquals(customOverride, registry.getModel(DefaultProviderRegistryFactory.OPENAI_PROVIDER_ID, ModelId("pinned-model"))?.capabilitiesOverride)
        assertEquals(64_000, registry.getModel(DefaultProviderRegistryFactory.OPENAI_PROVIDER_ID, ModelId("pinned-model"))?.contextWindowTokens)

        // Offline model not returned by subsequent discovery must be retained
        val secondDiscovery = registry.mergeDiscoveredModels(
            DefaultProviderRegistryFactory.OPENAI_PROVIDER_ID,
            listOf(ModelInfo(ModelId("discovered-new"), "Discovered New"))
        )
        assertEquals(1, secondDiscovery.retainedCount)
        assertNotNull(registry.getModel(DefaultProviderRegistryFactory.OPENAI_PROVIDER_ID, ModelId("pinned-model")))

        // Unknown model gets conservative capabilities (never fake vision/tools/reasoning/temperature/context)
        val cfg = ProviderConfig(
            id = DefaultProviderRegistryFactory.OPENAI_PROVIDER_ID,
            displayName = "OpenAI",
            adapterType = AdapterType.OPENAI,
            baseUrl = server.url("/v1").toString().trimEnd('/'),
            authScheme = AuthScheme.BEARER_TOKEN,
            allowCleartextLocal = true,
            declaredCapabilities = OpenAiProviderAdapter.DEFAULT_CAPABILITIES
        )
        val unknownCaps = registry.resolveModelCapabilities(
            DefaultProviderRegistryFactory.OPENAI_PROVIDER_ID,
            cfg,
            ModelId("totally-unknown-model")
        )
        assertFalse(unknownCaps.supportsStreaming)
        assertFalse(unknownCaps.supportsTemperature)
        assertFalse(unknownCaps.supportsToolCalling)
        assertFalse(unknownCaps.supportsVisionInput)
        assertFalse(unknownCaps.supportsReasoningTokens)
        assertNull(unknownCaps.maxContextTokensKnown)

        // Explicit live verification updates both registry and capability registry
        registry.markVerifiedLive(
            DefaultProviderRegistryFactory.OPENAI_PROVIDER_ID,
            verifiedAtEpochMs = 1_700_000_000_000L,
            verifiedModelId = ModelId("discovered-new")
        )
        assertEquals(
            CapabilityQualificationStatus.VERIFIED_LIVE,
            registry.get(DefaultProviderRegistryFactory.OPENAI_PROVIDER_ID)!!.qualificationStatus
        )
        assertEquals(
            CapabilityQualificationStatus.VERIFIED_LIVE,
            registry.capabilityRegistry.get(AdapterType.OPENAI)!!.qualificationStatus
        )
    }

    @Test
    fun vaultBackedClientUsesWithSecretWipesBufferAndHandlesMissingOrBrokenVault() = runBlocking {
        val vault = WipingTestVault()
        val ref = CredentialRef("openai_vault_key")
        vault.put(ref, dummyKey.toCharArray())

        val registry = DefaultProviderRegistryFactory.create()
        val client = VaultBackedProviderClient(registry, vault)
        val cfg = ProviderConfig(
            id = DefaultProviderRegistryFactory.OPENAI_PROVIDER_ID,
            displayName = "OpenAI Vault",
            adapterType = AdapterType.OPENAI,
            baseUrl = server.url("/v1").toString().trimEnd('/'),
            authScheme = AuthScheme.BEARER_TOKEN,
            credentialRef = ref,
            allowCleartextLocal = true,
            declaredCapabilities = OpenAiProviderAdapter.DEFAULT_CAPABILITIES
        )

        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"object":"list","has_more":false,"data":[{"id":"m1"}]}"""))
        val conn = client.testConnection(cfg)
        assertTrue(conn is ConnectionTestResult.Success)
        assertTrue(vault.lastBufferWiped)
        assertEquals("Bearer $dummyKey", server.takeRequest().getHeader("Authorization"))

        // Discovery merges cleanly and preserves catalog on failure
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"object":"list","data":[{"id":"m1"}]}"""))
        assertTrue(client.listAndMergeModels(cfg).isSuccess)
        assertEquals(1, registry.getCatalog(cfg.id).size)

        server.enqueue(MockResponse().setResponseCode(500).setBody("""{"error":{"message":"down"}}"""))
        assertTrue(client.listAndMergeModels(cfg).isFailure)
        assertEquals(1, registry.getCatalog(cfg.id).size) // unchanged on failure

        // Stream chat wipes buffer after completion
        vault.lastBufferWiped = false
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("data: {\"choices\":[{\"index\":0,\"delta\":{\"content\":\"hi\"},\"finish_reason\":\"stop\"}]}\n\ndata: [DONE]\n\n")
        )
        val events = client.streamChat(
            cfg,
            GenerationRequest(
                idempotencyKey = IdempotencyKey("idem-v1"),
                modelId = ModelId("m1"),
                messages = listOf(ChatMessage(MessageRole.USER, "Test"))
            )
        ).toList()
        assertEquals(FinishReason.STOP, (events.last() as StreamEvent.Completed).finishReason)
        assertTrue(vault.lastBufferWiped)

        // Missing credential in vault -> normalized AUTHENTICATION error
        val missingCfg = cfg.copy(credentialRef = CredentialRef("missing_alias"))
        val missingConn = client.testConnection(missingCfg)
        assertTrue(missingConn is ConnectionTestResult.Failure)
        assertEquals(ProviderErrorCategory.AUTHENTICATION, (missingConn as ConnectionTestResult.Failure).error.category)

        // Vault operation failure -> normalized AUTHENTICATION error
        vault.throwOnRead = true
        val brokenStream = client.streamChat(
            cfg,
            GenerationRequest(
                idempotencyKey = IdempotencyKey("idem-v2"),
                modelId = ModelId("m1"),
                messages = listOf(ChatMessage(MessageRole.USER, "Test"))
            )
        ).toList()
        assertEquals("VAULT_ERROR", (brokenStream.single() as StreamEvent.Failed).error.providerErrorCode)
    }

    private class WipingTestVault : SecretVault {
        private val store = mutableMapOf<String, CharArray>()
        var lastBufferWiped: Boolean = false
        var throwOnRead: Boolean = false

        override suspend fun put(credentialRef: CredentialRef, secret: CharArray) {
            store[credentialRef.value] = secret.copyOf()
            secret.fill('\u0000')
        }

        override suspend fun getFingerprint(credentialRef: CredentialRef): String? =
            if (store.containsKey(credentialRef.value)) "••••test" else null

        override suspend fun <T> withSecret(credentialRef: CredentialRef, block: suspend (secret: CharArray) -> T): T {
            if (throwOnRead) throw VaultOperationException("simulated vault error")
            val stored = store[credentialRef.value] ?: throw SecretNotFoundException(credentialRef)
            val copy = stored.copyOf()
            return try {
                block(copy)
            } finally {
                copy.fill('\u0000')
                lastBufferWiped = copy.all { it == '\u0000' }
            }
        }

        override suspend fun delete(credentialRef: CredentialRef) {
            store.remove(credentialRef.value)?.fill('\u0000')
        }

        override suspend fun exists(credentialRef: CredentialRef): Boolean =
            store.containsKey(credentialRef.value)
    }
}
