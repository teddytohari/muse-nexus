package id.musenexus.security

import id.musenexus.domain.model.CredentialRef
import id.musenexus.domain.security.SecretNotFoundException
import id.musenexus.domain.security.VaultOperationException
import java.io.File
import java.nio.file.Files
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AesGcmSecretVaultTest {

    private lateinit var tempDir: File

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("muse-nexus-vault-test").toFile()
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    private fun generateTestAesKey(): SecretKey =
        KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    private class FakeKeyProvider(
        private var key: SecretKey? = null,
        private val unavailableError: Throwable? = null,
        private val invalidatedError: Throwable? = null
    ) : VaultKeyProvider {
        override fun getOrCreateMasterKey(): SecretKey {
            invalidatedError?.let { throw it }
            unavailableError?.let { throw it }
            return key ?: error("No key configured")
        }

        override fun isKeyAvailable(): Boolean = unavailableError == null && invalidatedError == null && key != null

        fun replaceKey(newKey: SecretKey) {
            key = newKey
        }
    }

    private fun buildVault(keyProvider: VaultKeyProvider): DefaultSecretVault {
        val storage = FileVaultStorage(baseDir = tempDir)
        val crypto = AesGcmCryptoEngine(useProviderGeneratedIv = false)
        return DefaultSecretVault(
            keyProvider = keyProvider,
            cryptoEngine = crypto,
            storage = storage
        )
    }

    @Test
    fun putGetFingerprintAndDeleteRoundTripWithNoPlaintextOnDisk() = runTest {
        val vault = buildVault(FakeKeyProvider(generateTestAesKey()))
        val ref = CredentialRef("openai_main")
        val rawSecret = "TEST-SECRET-ROUNDTRIP-ABCD"
        val secretChars = rawSecret.toCharArray()

        assertFalse(vault.exists(ref))
        assertNull(vault.getFingerprint(ref))

        vault.put(ref, secretChars)
        secretChars.fill('\u0000')

        assertTrue(vault.exists(ref))
        assertEquals("••••ABCD", vault.getFingerprint(ref))

        // Verify persisted files contain NO plaintext secret
        val files = tempDir.walkTopDown().filter { it.isFile }.toList()
        assertTrue(files.isNotEmpty())
        for (file in files) {
            val content = String(file.readBytes(), Charsets.ISO_8859_1)
            assertFalse("Plaintext secret leaked in ${file.name}", content.contains(rawSecret))
        }

        val recoveredLength = vault.withSecret(ref) { secret ->
            assertEquals(rawSecret, String(secret))
            secret.size
        }
        assertEquals(rawSecret.length, recoveredLength)

        vault.delete(ref)
        assertFalse(vault.exists(ref))
        assertNull(vault.getFingerprint(ref))
        assertThrows<SecretNotFoundException> {
            vault.withSecret(ref) { it.size }
        }
    }

    @Test
    fun differentCredentialsAreIsolatedAndSwappedCiphertextFailsAuthTag() = runTest {
        val storage = FileVaultStorage(baseDir = tempDir)
        val vault = DefaultSecretVault(
            keyProvider = FakeKeyProvider(generateTestAesKey()),
            cryptoEngine = AesGcmCryptoEngine(useProviderGeneratedIv = false),
            storage = storage
        )
        val openAiRef = CredentialRef("openai_key")
        val geminiRef = CredentialRef("gemini_key")

        vault.put(openAiRef, "OPENAI_TEST_SECRET_1111".toCharArray())
        vault.put(geminiRef, "GEMINI_TEST_SECRET_2222".toCharArray())

        assertEquals("OPENAI_TEST_SECRET_1111", vault.withSecret(openAiRef) { String(it) })
        assertEquals("GEMINI_TEST_SECRET_2222", vault.withSecret(geminiRef) { String(it) })

        // Swap ciphertext bytes of openAi into gemini -> GCM AAD MUST reject it!
        val openAiCipherBytes = storage.readCiphertext(openAiRef)!!
        storage.writeCiphertext(geminiRef, openAiCipherBytes)

        assertThrows<VaultOperationException> {
            vault.withSecret(geminiRef) { it.size }
        }
    }

    @Test
    fun repeatedEncryptionProducesDistinctRandomIvs() = runTest {
        val storage = FileVaultStorage(baseDir = tempDir)
        val vault = DefaultSecretVault(
            keyProvider = FakeKeyProvider(generateTestAesKey()),
            cryptoEngine = AesGcmCryptoEngine(useProviderGeneratedIv = false),
            storage = storage
        )
        val ref = CredentialRef("repeat_ref")
        vault.put(ref, "IDENTICAL_SECRET_VALUE_9999".toCharArray())
        val firstEnvelope = VaultCipherEnvelope.decode(storage.readCiphertext(ref)!!)

        vault.put(ref, "IDENTICAL_SECRET_VALUE_9999".toCharArray())
        val secondEnvelope = VaultCipherEnvelope.decode(storage.readCiphertext(ref)!!)

        assertFalse(firstEnvelope.iv.contentEquals(secondEnvelope.iv))
        assertFalse(firstEnvelope.ciphertextWithTag.contentEquals(secondEnvelope.ciphertextWithTag))
    }

    @Test
    fun wrongKeyCorruptAndTruncatedCiphertextAreRejectedWithoutLeakingSecret() = runTest {
        val keyProvider = FakeKeyProvider(generateTestAesKey())
        val storage = FileVaultStorage(baseDir = tempDir)
        val vault = DefaultSecretVault(
            keyProvider = keyProvider,
            cryptoEngine = AesGcmCryptoEngine(useProviderGeneratedIv = false),
            storage = storage
        )
        val ref = CredentialRef("tamper_ref")
        val canary = "CANARY_SECRET_TOKEN_7777"
        vault.put(ref, canary.toCharArray())

        // Flip a byte inside ciphertext/tag
        val original = storage.readCiphertext(ref)!!
        val tampered = original.copyOf().also { it[it.lastIndex] = (it[it.lastIndex].toInt() xor 0xFF).toByte() }
        storage.writeCiphertext(ref, tampered)
        val tamperError = captureThrowable<VaultOperationException> { vault.withSecret(ref) { it.size } }
        assertFalse(tamperError.message.orEmpty().contains(canary))

        // Truncated ciphertext
        storage.writeCiphertext(ref, original.copyOf(original.size - 12))
        assertThrows<VaultOperationException> { vault.withSecret(ref) { it.size } }

        // Wrong master key
        storage.writeCiphertext(ref, original)
        keyProvider.replaceKey(generateTestAesKey())
        val wrongKeyError = captureThrowable<VaultOperationException> { vault.withSecret(ref) { it.size } }
        assertFalse(wrongKeyError.message.orEmpty().contains(canary))
    }

    @Test
    fun secretBufferIsZeroedOnSuccessAndWhenCallbackThrows() = runTest {
        val vault = buildVault(FakeKeyProvider(generateTestAesKey()))
        val ref = CredentialRef("wipe_ref")
        vault.put(ref, "SENSITIVE_BUFFER_TEST_8888".toCharArray())

        var successBuf: CharArray? = null
        vault.withSecret(ref) { buf ->
            successBuf = buf
            buf.size
        }
        assertTrue(successBuf!!.all { it == '\u0000' })

        var failureBuf: CharArray? = null
        val thrown = captureThrowable<IllegalStateException> {
            vault.withSecret(ref) { buf ->
                failureBuf = buf
                throw IllegalStateException("caller boom")
            }
        }
        assertEquals("caller boom", thrown.message)
        assertTrue(failureBuf!!.all { it == '\u0000' })
    }

    @Test
    fun keystoreUnavailableAndKeyInvalidatedErrorsMapExplicitly() = runTest {
        val unavailableVault = buildVault(
            FakeKeyProvider(unavailableError = VaultOperationException("AndroidKeyStore unavailable"))
        )
        val invalidatedVault = buildVault(
            FakeKeyProvider(invalidatedError = VaultKeyInvalidatedException("Master key invalidated"))
        )
        val ref = CredentialRef("keystore_err_ref")

        assertThrows<VaultOperationException> {
            unavailableVault.put(ref, "TEST_SECRET_1234".toCharArray())
        }
        assertThrows<VaultKeyInvalidatedException> {
            invalidatedVault.put(ref, "TEST_SECRET_1234".toCharArray())
        }
    }

    @Test
    fun vaultKeyInvalidatedExceptionIsRecognizedAsVaultOperationException() {
        val cause = IllegalStateException("keystore state changed")
        val exception: Throwable = VaultKeyInvalidatedException("Master vault key was permanently invalidated", cause)

        assertTrue(exception is VaultKeyInvalidatedException)
        assertTrue(exception is VaultOperationException)
        assertTrue(exception is id.musenexus.domain.security.SecretVaultException)
        assertEquals("Master vault key was permanently invalidated", exception.message)
        assertEquals(cause, exception.cause)
    }

    @Test
    fun emptySecretRejectedAndRedactingLoggerScrubsSecrets() = runTest {
        val vault = buildVault(FakeKeyProvider(generateTestAesKey()))
        val ref = CredentialRef("empty_ref")
        assertThrows<IllegalArgumentException> {
            vault.put(ref, CharArray(0))
        }

        val logged = mutableListOf<String>()
        val logger = RedactingLogger { _, tag, message -> logged += "$tag:$message" }
        logger.e("Vault", "Failed with Authorization: Bearer topSecretValue999", activeSecrets = listOf("topSecretValue999"))
        assertEquals(1, logged.size)
        assertFalse(logged[0].contains("topSecretValue999"))
        assertTrue(logged[0].contains("[REDACTED]"))
    }

    private suspend inline fun <reified T : Throwable> assertThrows(crossinline block: suspend () -> Unit) {
        captureThrowable<T>(block)
    }

    private suspend inline fun <reified T : Throwable> captureThrowable(crossinline block: suspend () -> Unit): T {
        try {
            block()
            throw AssertionError("Expected ${T::class.simpleName}")
        } catch (ex: Throwable) {
            if (ex is T) return ex
            throw AssertionError("Expected ${T::class.simpleName} but got ${ex::class.simpleName}: ${ex.message}", ex)
        }
    }
}
