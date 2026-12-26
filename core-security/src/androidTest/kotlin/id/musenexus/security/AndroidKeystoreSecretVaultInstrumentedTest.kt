package id.musenexus.security

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import id.musenexus.domain.model.CredentialRef
import id.musenexus.domain.security.SecretNotFoundException
import id.musenexus.domain.security.VaultOperationException
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Instrumented test exercising REAL Android Keystore AES-256-GCM integration.
 * Must be executed on an Android emulator or physical device (not mocked JVM).
 * NOTE: CI only compiles this test (:core-security:compileDebugAndroidTestKotlin);
 * runtime execution requires a physical device or emulator.
 */
@RunWith(AndroidJUnit4::class)
class AndroidKeystoreSecretVaultInstrumentedTest {

    @Test
    fun realAndroidKeystoreRoundTripUpdateIsolateTamperRejectAndWipeBuffer() = runTest {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val vault = AndroidKeystoreSecretVault.create(context)
        val refA = CredentialRef("inst_test_a")
        val refB = CredentialRef("inst_test_b")

        try {
            // Create & isolate
            val secretA = "INSTRUMENTED_SECRET_A_1234".toCharArray()
            val secretB = "INSTRUMENTED_SECRET_B_5678".toCharArray()
            vault.put(refA, secretA)
            vault.put(refB, secretB)
            secretA.fill('\u0000')
            secretB.fill('\u0000')

            assertTrue(vault.exists(refA))
            assertEquals("••••1234", vault.getFingerprint(refA))

            var bufA: CharArray? = null
            vault.withSecret(refA) { secret ->
                bufA = secret
                assertEquals("INSTRUMENTED_SECRET_A_1234", String(secret))
            }
            assertTrue(bufA!!.all { it == '\u0000' })
            assertEquals("INSTRUMENTED_SECRET_B_5678", vault.withSecret(refB) { String(it) })

            // Update / overwrite produces distinct IV and updated secret
            val storage = FileVaultStorage(File(context.noBackupFilesDir, "vault"))
            val firstEnvelope = VaultCipherEnvelope.decode(storage.readCiphertext(refA)!!)
            val updatedA = "INSTRUMENTED_SECRET_A_9999".toCharArray()
            vault.put(refA, updatedA)
            updatedA.fill('\u0000')
            val secondEnvelope = VaultCipherEnvelope.decode(storage.readCiphertext(refA)!!)
            assertFalse(firstEnvelope.iv.contentEquals(secondEnvelope.iv))
            assertEquals("••••9999", vault.getFingerprint(refA))
            assertEquals("INSTRUMENTED_SECRET_A_9999", vault.withSecret(refA) { String(it) })

            // Tampered ciphertext rejected by AES-GCM authentication tag
            val raw = storage.readCiphertext(refA)!!
            val tampered = raw.copyOf().also { it[it.lastIndex] = (it[it.lastIndex].toInt() xor 0xFF).toByte() }
            storage.writeCiphertext(refA, tampered)
            val tamperRejected = try {
                vault.withSecret(refA) { it.size }
                false
            } catch (_: VaultOperationException) {
                true
            }
            assertTrue(tamperRejected)

            // Truncated ciphertext rejected
            storage.writeCiphertext(refA, raw.copyOf(raw.size - 10))
            val truncRejected = try {
                vault.withSecret(refA) { it.size }
                false
            } catch (_: VaultOperationException) {
                true
            }
            assertTrue(truncRejected)

            // Delete & confirm SecretNotFoundException
            vault.delete(refA)
            assertFalse(vault.exists(refA))
            val missing = try {
                vault.withSecret(refA) { it.size }
                false
            } catch (_: SecretNotFoundException) {
                true
            }
            assertTrue(missing)
        } finally {
            vault.delete(refA)
            vault.delete(refB)
        }
    }
}
