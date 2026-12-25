package id.musenexus.security

import id.musenexus.domain.model.CredentialRef
import id.musenexus.domain.security.VaultOperationException
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Authenticated AES-256-GCM engine binding each ciphertext to its [CredentialRef] via AAD
 * so encrypted files cannot be swapped across different provider aliases.
 */
internal class AesGcmCryptoEngine(
    private val useProviderGeneratedIv: Boolean
) {
    private val secureRandom = SecureRandom()

    fun encrypt(
        key: SecretKey,
        credentialRef: CredentialRef,
        plaintext: CharArray
    ): ByteArray {
        val plaintextBytes = encodeUtf8(plaintext)
        val aad = buildAad(credentialRef)
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            val iv = if (useProviderGeneratedIv) {
                // AndroidKeyStore enforces setRandomizedEncryptionRequired(true) and forbids caller IV on encrypt.
                cipher.init(Cipher.ENCRYPT_MODE, key)
                cipher.iv ?: throw VaultOperationException("Keystore cipher did not return an IV")
            } else {
                val generated = ByteArray(VaultCipherEnvelope.REQUIRED_IV_LENGTH)
                secureRandom.nextBytes(generated)
                cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LENGTH_BITS, generated))
                generated
            }
            cipher.updateAAD(aad)
            val ciphertextWithTag = cipher.doFinal(plaintextBytes)
            VaultCipherEnvelope.encode(iv = iv, ciphertextWithTag = ciphertextWithTag)
        } catch (ex: VaultOperationException) {
            throw ex
        } catch (ex: Exception) {
            throw VaultOperationException("Failed to encrypt credential", ex)
        } finally {
            plaintextBytes.fill(0)
        }
    }

    fun decrypt(
        key: SecretKey,
        credentialRef: CredentialRef,
        encodedEnvelope: ByteArray
    ): CharArray {
        val envelope = try {
            VaultCipherEnvelope.decode(encodedEnvelope)
        } catch (ex: VaultFormatException) {
            throw VaultOperationException("Invalid or corrupted credential envelope", ex)
        }

        val aad = buildAad(credentialRef)
        var decryptedBytes: ByteArray? = null
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            val spec = GCMParameterSpec(GCM_TAG_LENGTH_BITS, envelope.iv)
            cipher.init(Cipher.DECRYPT_MODE, key, spec)
            cipher.updateAAD(aad)
            decryptedBytes = cipher.doFinal(envelope.ciphertextWithTag)
            decodeUtf8(decryptedBytes)
        } catch (ex: AEADBadTagException) {
            throw VaultOperationException("Credential authentication failed (corrupt or mismatched key/alias)", ex)
        } catch (ex: VaultOperationException) {
            throw ex
        } catch (ex: Exception) {
            throw VaultOperationException("Failed to decrypt credential", ex)
        } finally {
            decryptedBytes?.fill(0)
        }
    }

    private fun buildAad(credentialRef: CredentialRef): ByteArray =
        "id.musenexus.vault:v${VaultCipherEnvelope.CURRENT_VERSION}:${credentialRef.value}"
            .toByteArray(Charsets.UTF_8)

    private fun encodeUtf8(chars: CharArray): ByteArray {
        val charBuffer = CharBuffer.wrap(chars)
        val byteBuffer = Charsets.UTF_8.encode(charBuffer)
        return try {
            val bytes = ByteArray(byteBuffer.remaining())
            byteBuffer.get(bytes)
            bytes
        } finally {
            if (byteBuffer.hasArray()) {
                byteBuffer.array().fill(0)
            }
        }
    }

    private fun decodeUtf8(bytes: ByteArray): CharArray {
        val byteBuffer = ByteBuffer.wrap(bytes)
        val charBuffer = Charsets.UTF_8.decode(byteBuffer)
        return try {
            val chars = CharArray(charBuffer.remaining())
            charBuffer.get(chars)
            chars
        } finally {
            if (charBuffer.hasArray()) {
                charBuffer.array().fill('\u0000')
            }
        }
    }

    companion object {
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_LENGTH_BITS = 128
    }
}
