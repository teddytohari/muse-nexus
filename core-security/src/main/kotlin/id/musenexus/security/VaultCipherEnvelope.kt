package id.musenexus.security

import java.nio.ByteBuffer

class VaultFormatException(message: String) : RuntimeException(message)

/**
 * Versioned binary envelope for encrypted vault entries.
 * Layout: [MAGIC: 4 bytes "MNV1"] [VERSION: 1 byte] [IV_LEN: 1 byte] [IV: 12 bytes] [CIPHERTEXT+TAG: >= 17 bytes]
 */
data class VaultCipherEnvelope(
    val version: Byte,
    val iv: ByteArray,
    val ciphertextWithTag: ByteArray
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is VaultCipherEnvelope) return false
        return version == other.version &&
            iv.contentEquals(other.iv) &&
            ciphertextWithTag.contentEquals(other.ciphertextWithTag)
    }

    override fun hashCode(): Int {
        var result = version.toInt()
        result = 31 * result + iv.contentHashCode()
        result = 31 * result + ciphertextWithTag.contentHashCode()
        return result
    }

    override fun toString(): String =
        "VaultCipherEnvelope(version=$version, ivBytes=${iv.size}, payloadBytes=${ciphertextWithTag.size})"

    companion object {
        private val MAGIC = byteArrayOf('M'.code.toByte(), 'N'.code.toByte(), 'V'.code.toByte(), '1'.code.toByte())
        const val CURRENT_VERSION: Byte = 1
        const val REQUIRED_IV_LENGTH: Int = 12
        const val GCM_TAG_LENGTH_BYTES: Int = 16
        private const val HEADER_LENGTH: Int = 4 + 1 + 1
        private const val MIN_CIPHERTEXT_WITH_TAG_LENGTH: Int = GCM_TAG_LENGTH_BYTES + 1

        fun encode(iv: ByteArray, ciphertextWithTag: ByteArray, version: Byte = CURRENT_VERSION): ByteArray {
            if (version != CURRENT_VERSION) {
                throw VaultFormatException("Unsupported vault envelope version: $version")
            }
            if (iv.size != REQUIRED_IV_LENGTH) {
                throw VaultFormatException("Invalid IV length: expected $REQUIRED_IV_LENGTH bytes")
            }
            if (ciphertextWithTag.size < MIN_CIPHERTEXT_WITH_TAG_LENGTH) {
                throw VaultFormatException("Ciphertext payload is shorter than minimum authenticated length")
            }
            val totalLength = HEADER_LENGTH + iv.size + ciphertextWithTag.size
            val buffer = ByteBuffer.allocate(totalLength)
            buffer.put(MAGIC)
            buffer.put(version)
            buffer.put(iv.size.toByte())
            buffer.put(iv)
            buffer.put(ciphertextWithTag)
            return buffer.array()
        }

        fun decode(encoded: ByteArray): VaultCipherEnvelope {
            if (encoded.size < HEADER_LENGTH + REQUIRED_IV_LENGTH + MIN_CIPHERTEXT_WITH_TAG_LENGTH) {
                throw VaultFormatException("Vault envelope is truncated or too short")
            }
            for (i in MAGIC.indices) {
                if (encoded[i] != MAGIC[i]) {
                    throw VaultFormatException("Invalid vault envelope magic header")
                }
            }
            val version = encoded[4]
            if (version != CURRENT_VERSION) {
                throw VaultFormatException("Unsupported vault envelope version: $version")
            }
            val ivLength = encoded[5].toInt() and 0xFF
            if (ivLength != REQUIRED_IV_LENGTH) {
                throw VaultFormatException("Unsupported vault IV length: $ivLength")
            }
            val ivStart = HEADER_LENGTH
            val ivEnd = ivStart + ivLength
            if (encoded.size - ivEnd < MIN_CIPHERTEXT_WITH_TAG_LENGTH) {
                throw VaultFormatException("Vault ciphertext payload is truncated")
            }
            val iv = encoded.copyOfRange(ivStart, ivEnd)
            val ciphertext = encoded.copyOfRange(ivEnd, encoded.size)
            return VaultCipherEnvelope(
                version = version,
                iv = iv,
                ciphertextWithTag = ciphertext
            )
        }
    }
}
