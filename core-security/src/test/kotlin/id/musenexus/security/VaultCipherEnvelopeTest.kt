package id.musenexus.security

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VaultCipherEnvelopeTest {

    @Test
    fun encodeDecodeRoundTripPreservesIvAndCiphertext() {
        val iv = ByteArray(12) { (it + 1).toByte() }
        val ciphertext = ByteArray(24) { (it * 3).toByte() }

        val encoded = VaultCipherEnvelope.encode(iv, ciphertext)
        val decoded = VaultCipherEnvelope.decode(encoded)

        assertEquals(VaultCipherEnvelope.CURRENT_VERSION, decoded.version)
        assertArrayEquals(iv, decoded.iv)
        assertArrayEquals(ciphertext, decoded.ciphertextWithTag)
    }

    @Test
    fun decodeRejectsInvalidMagicUnsupportedVersionBadIvAndTruncatedPayload() {
        val validIv = ByteArray(12) { 1 }
        val validCipher = ByteArray(20) { 2 }
        val valid = VaultCipherEnvelope.encode(validIv, validCipher)

        // Bad magic
        val badMagic = valid.copyOf().also { it[0] = 'X'.code.toByte() }
        assertThrowsEnvelopeError { VaultCipherEnvelope.decode(badMagic) }

        // Unsupported version
        val badVersion = valid.copyOf().also { it[4] = 99.toByte() }
        assertThrowsEnvelopeError { VaultCipherEnvelope.decode(badVersion) }

        // Invalid IV length
        val badIvLen = valid.copyOf().also { it[5] = 8.toByte() }
        assertThrowsEnvelopeError { VaultCipherEnvelope.decode(badIvLen) }

        // Truncated header / body / tag too short
        assertThrowsEnvelopeError { VaultCipherEnvelope.decode(ByteArray(0)) }
        assertThrowsEnvelopeError { VaultCipherEnvelope.decode(valid.copyOf(5)) }
        assertThrowsEnvelopeError { VaultCipherEnvelope.decode(valid.copyOf(valid.size - 10)) }
        assertThrowsEnvelopeError { VaultCipherEnvelope.encode(ByteArray(8), validCipher) }
        assertThrowsEnvelopeError { VaultCipherEnvelope.encode(validIv, ByteArray(16)) }
    }

    @Test
    fun decodeExceptionDoesNotExposeRawBytes() {
        val fakePayload = "SENSITIVE_CANARY_12345".encodeToByteArray()
        val error = try {
            VaultCipherEnvelope.decode(fakePayload)
            null
        } catch (ex: VaultFormatException) {
            ex
        }
        assertTrue(error != null)
        assertTrue(!error!!.message.orEmpty().contains("SENSITIVE_CANARY_12345"))
    }

    private fun assertThrowsEnvelopeError(block: () -> Unit) {
        try {
            block()
            throw AssertionError("Expected VaultFormatException")
        } catch (_: VaultFormatException) {
            // expected
        }
    }
}
