package id.musenexus.security

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import id.musenexus.domain.model.CredentialRef
import id.musenexus.domain.security.SecretNotFoundException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Instrumented test exercising REAL Android Keystore AES-256-GCM integration.
 * Must be executed on an Android emulator or physical device (not mocked JVM).
 */
@RunWith(AndroidJUnit4::class)
class AndroidKeystoreSecretVaultInstrumentedTest {

    @Test
    fun realAndroidKeystoreRoundTripIsolatesCredentialsAndWipesBuffer() = runTest {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val vault = AndroidKeystoreSecretVault.create(context)
        val refA = CredentialRef("inst_test_a")
        val refB = CredentialRef("inst_test_b")

        try {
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
