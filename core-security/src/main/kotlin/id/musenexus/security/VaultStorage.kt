package id.musenexus.security

import id.musenexus.domain.model.CredentialRef
import id.musenexus.domain.security.VaultOperationException
import java.io.File
import java.security.MessageDigest

internal interface VaultStorage {
    fun writeCiphertext(credentialRef: CredentialRef, bytes: ByteArray)
    fun readCiphertext(credentialRef: CredentialRef): ByteArray?
    fun writeFingerprint(credentialRef: CredentialRef, maskedFingerprint: String)
    fun readFingerprint(credentialRef: CredentialRef): String?
    fun delete(credentialRef: CredentialRef)
    fun exists(credentialRef: CredentialRef): Boolean
}

/**
 * Stores encrypted credential envelopes inside app-private no-backup directory.
 * Filenames are SHA-256 hashes of [CredentialRef] so alias values never touch filesystem paths.
 */
internal class FileVaultStorage(
    private val baseDir: File
) : VaultStorage {

    override fun writeCiphertext(credentialRef: CredentialRef, bytes: ByteArray) {
        ensureDir()
        writeAtomic(cipherFile(credentialRef), bytes)
    }

    override fun readCiphertext(credentialRef: CredentialRef): ByteArray? {
        val file = cipherFile(credentialRef)
        if (!file.exists()) return null
        return try {
            file.readBytes()
        } catch (ex: Exception) {
            throw VaultOperationException("Failed to read encrypted credential file", ex)
        }
    }

    override fun writeFingerprint(credentialRef: CredentialRef, maskedFingerprint: String) {
        ensureDir()
        writeAtomic(fingerprintFile(credentialRef), maskedFingerprint.toByteArray(Charsets.UTF_8))
    }

    override fun readFingerprint(credentialRef: CredentialRef): String? {
        val file = fingerprintFile(credentialRef)
        if (!file.exists()) return null
        return try {
            file.readText(Charsets.UTF_8)
        } catch (ex: Exception) {
            throw VaultOperationException("Failed to read credential fingerprint", ex)
        }
    }

    override fun delete(credentialRef: CredentialRef) {
        val cipher = cipherFile(credentialRef)
        val fp = fingerprintFile(credentialRef)
        if (cipher.exists() && !cipher.delete()) {
            throw VaultOperationException("Failed to delete encrypted credential file")
        }
        if (fp.exists() && !fp.delete()) {
            throw VaultOperationException("Failed to delete credential fingerprint file")
        }
    }

    override fun exists(credentialRef: CredentialRef): Boolean = cipherFile(credentialRef).exists()

    private fun ensureDir() {
        if (!baseDir.exists() && !baseDir.mkdirs()) {
            throw VaultOperationException("Unable to create private vault directory")
        }
    }

    private fun writeAtomic(target: File, data: ByteArray) {
        val temp = File(baseDir, "${target.name}.tmp")
        try {
            temp.writeBytes(data)
            if (target.exists() && !target.delete()) {
                throw VaultOperationException("Unable to replace existing vault file")
            }
            if (!temp.renameTo(target)) {
                target.writeBytes(data)
                temp.delete()
            }
        } catch (ex: VaultOperationException) {
            temp.delete()
            throw ex
        } catch (ex: Exception) {
            temp.delete()
            throw VaultOperationException("Failed to write vault file atomically", ex)
        }
    }

    private fun cipherFile(credentialRef: CredentialRef): File =
        File(baseDir, "${hashRef(credentialRef)}.bin")

    private fun fingerprintFile(credentialRef: CredentialRef): File =
        File(baseDir, "${hashRef(credentialRef)}.fp")

    private fun hashRef(credentialRef: CredentialRef): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(credentialRef.value.toByteArray(Charsets.UTF_8))
        return buildString(digest.size * 2) {
            for (byte in digest) {
                val hex = (byte.toInt() and 0xFF).toString(16)
                if (hex.length == 1) append('0')
                append(hex)
            }
        }
    }
}
