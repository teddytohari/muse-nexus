package id.musenexus.domain.security

import id.musenexus.domain.model.CredentialRef
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SecurityPoliciesAndVaultTest {

    @Test
    fun secretFingerprintMasksShortAndLongSecretsSafely() {
        assertEquals("••••", SecretFingerprint.mask("short".toCharArray()))
        assertEquals("••••", SecretFingerprint.mask("1234567".toCharArray()))
        assertEquals("••••7890", SecretFingerprint.mask("abcd1234567890".toCharArray()))
        assertThrowsIllegalArg { SecretFingerprint.mask(CharArray(0)) }
    }

    @Test
    fun secretVaultContractSupportsDependencyInversionAndWipesCallbackBuffer() = runTest {
        val store = mutableMapOf<CredentialRef, CharArray>()
        val inMemoryVault = object : SecretVault {
            override suspend fun put(credentialRef: CredentialRef, secret: CharArray) {
                require(secret.isNotEmpty()) { "Secret must not be empty" }
                store[credentialRef] = secret.copyOf()
            }

            override suspend fun getFingerprint(credentialRef: CredentialRef): String? =
                store[credentialRef]?.let { SecretFingerprint.mask(it) }

            override suspend fun <T> withSecret(
                credentialRef: CredentialRef,
                block: suspend (secret: CharArray) -> T
            ): T {
                val stored = store[credentialRef] ?: throw SecretNotFoundException(credentialRef)
                val buffer = stored.copyOf()
                return try {
                    block(buffer)
                } finally {
                    buffer.fill('\u0000')
                }
            }

            override suspend fun delete(credentialRef: CredentialRef) {
                store.remove(credentialRef)?.fill('\u0000')
            }

            override suspend fun exists(credentialRef: CredentialRef): Boolean = store.containsKey(credentialRef)
        }

        val ref = CredentialRef("gemini_test_ref")
        assertFalse(inMemoryVault.exists(ref))
        assertNull(inMemoryVault.getFingerprint(ref))

        val missingError = try {
            inMemoryVault.withSecret(ref) { it.size }
            false
        } catch (_: SecretNotFoundException) {
            true
        }
        assertTrue(missingError)

        val inputBuffer = "DUMMY_TOKEN_9999".toCharArray()
        inMemoryVault.put(ref, inputBuffer)
        inputBuffer.fill('\u0000')
        assertTrue(inMemoryVault.exists(ref))
        assertEquals("••••9999", inMemoryVault.getFingerprint(ref))

        var capturedOnSuccess: CharArray? = null
        val len = inMemoryVault.withSecret(ref) { secret ->
            capturedOnSuccess = secret
            secret.size
        }
        assertEquals(16, len)
        assertTrue(capturedOnSuccess!!.all { it == '\u0000' })

        var capturedOnFailure: CharArray? = null
        val threw = try {
            inMemoryVault.withSecret(ref) { secret ->
                capturedOnFailure = secret
                throw IllegalStateException("simulated failure")
            }
            false
        } catch (_: IllegalStateException) {
            true
        }
        assertTrue(threw)
        assertTrue(capturedOnFailure!!.all { it == '\u0000' })

        inMemoryVault.delete(ref)
        assertFalse(inMemoryVault.exists(ref))
    }

    @Test
    fun urlSafetyPolicyEnforcesHttpsAndRestrictsCleartextToLocalHosts() {
        assertTrue(UrlSafetyPolicy.validateBaseUrl("https://api.openai.com/v1", false) is UrlValidationResult.Valid)
        assertTrue(UrlSafetyPolicy.validateBaseUrl("http://localhost:11434", true) is UrlValidationResult.Valid)
        assertTrue(UrlSafetyPolicy.validateBaseUrl("http://127.0.0.1:11434/v1", true) is UrlValidationResult.Valid)
        assertTrue(UrlSafetyPolicy.validateBaseUrl("http://[::1]:11434", true) is UrlValidationResult.Valid)
        assertTrue(UrlSafetyPolicy.validateBaseUrl("http://10.0.2.2:11434", true) is UrlValidationResult.Valid)
        assertTrue(UrlSafetyPolicy.validateBaseUrl("http://172.16.0.5:11434", true) is UrlValidationResult.Valid)
        assertTrue(UrlSafetyPolicy.validateBaseUrl("http://192.168.1.25:11434", true) is UrlValidationResult.Valid)
        assertTrue(UrlSafetyPolicy.validateBaseUrl("http://ollama.local:11434", true) is UrlValidationResult.Valid)

        // Rejected cases
        assertTrue(UrlSafetyPolicy.validateBaseUrl("http://localhost:11434", false) is UrlValidationResult.Invalid)
        assertTrue(UrlSafetyPolicy.validateBaseUrl("http://example.com/v1", true) is UrlValidationResult.Invalid)
        assertTrue(UrlSafetyPolicy.validateBaseUrl("http://172.32.0.1:11434", true) is UrlValidationResult.Invalid)
        assertTrue(UrlSafetyPolicy.validateBaseUrl("http://0.0.0.0:11434", true) is UrlValidationResult.Invalid)
        assertTrue(UrlSafetyPolicy.validateBaseUrl("ftp://api.openai.com", false) is UrlValidationResult.Invalid)
        assertTrue(UrlSafetyPolicy.validateBaseUrl("https://user:pass@api.openai.com", false) is UrlValidationResult.Invalid)
        assertTrue(UrlSafetyPolicy.validateBaseUrl("https://api.openai.com?api_key=abc", false) is UrlValidationResult.Invalid)
        assertTrue(UrlSafetyPolicy.validateBaseUrl("https://api.openai.com#frag", false) is UrlValidationResult.Invalid)
        assertTrue(UrlSafetyPolicy.validateBaseUrl("not-a-url", false) is UrlValidationResult.Invalid)
        assertTrue(UrlSafetyPolicy.validateBaseUrl("http://192.168.999.1:11434", true) is UrlValidationResult.Invalid)
        assertTrue(UrlSafetyPolicy.validateBaseUrl("http://010.0.0.1:11434", true) is UrlValidationResult.Invalid)
    }

    @Test
    fun redactionPolicyScrubsActiveSecretsHeadersQueryParamsAndKnownTokens() {
        val fakeActiveSecret = "custom-provider-secret-value-42"
        val fakeOpenAiLike = "sk-proj-" + "A1b2C3d4E5f6G7h8I9j0"
        val fakeGeminiLike = "AIza" + "SyFakeTestValue123456789012345"
        val input = """
            Failed calling https://example.test/v1/stream?api_key=querySecret123&apikey=altQuerySecret456&mode=sse
            Authorization: Bearer $fakeActiveSecret
            "x-api-key": "$fakeOpenAiLike"
            x-goog-api-key: $fakeGeminiLike
            Cookie: session=abcDEF12345
        """.trimIndent()

        val redacted = RedactionPolicy.redact(input, activeSecrets = listOf(fakeActiveSecret, "  ", "xy"))

        assertFalse(redacted.contains(fakeActiveSecret))
        assertFalse(redacted.contains("querySecret123"))
        assertFalse(redacted.contains("altQuerySecret456"))
        assertFalse(redacted.contains(fakeOpenAiLike))
        assertFalse(redacted.contains(fakeGeminiLike))
        assertFalse(redacted.contains("abcDEF12345"))
        assertTrue(redacted.contains(RedactionPolicy.REDACTED_MARKER))
        assertTrue(redacted.contains("mode=sse"))
    }

    @Test
    fun redactionPolicyRedactsSensitiveHeaderMapEntriesCaseInsensitively() {
        val headers = mapOf(
            "Content-Type" to "application/json",
            "authorization" to "Bearer secret12345",
            "X-API-Key" to "secret-key-val",
            "Set-Cookie" to "sid=999",
            "X-Request-Id" to "req-123"
        )
        val redacted = RedactionPolicy.redactHeaders(headers)

        assertEquals("application/json", redacted["Content-Type"])
        assertEquals("req-123", redacted["X-Request-Id"])
        assertEquals(RedactionPolicy.REDACTED_MARKER, redacted["authorization"])
        assertEquals(RedactionPolicy.REDACTED_MARKER, redacted["X-API-Key"])
        assertEquals(RedactionPolicy.REDACTED_MARKER, redacted["Set-Cookie"])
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
