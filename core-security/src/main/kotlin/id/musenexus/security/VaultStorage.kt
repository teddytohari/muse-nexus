package id.musenexus.security

import id.musenexus.domain.model.CredentialRef
import id.musenexus.domain.security.VaultOperationException
import java.io.File
import java.io.FileOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

internal interface VaultStorage {
    fun writeCiphertext(credentialRef: CredentialRef, bytes: ByteArray)
    fun readCiphertext(credentialRef: CredentialRef): ByteArray?
    fun writeFingerprint(credentialRef: CredentialRef, maskedFingerprint: String)
    fun readFingerprint(credentialRef: CredentialRef): String?
    fun delete(credentialRef: CredentialRef)
    fun exists(credentialRef: CredentialRef): Boolean
}

internal interface VaultFileOps {
    fun createTempFile(baseDir: File, prefix: String): File
    fun writeAndSync(file: File, data: ByteArray)
    fun atomicMove(source: File, target: File)
}

/**
 * Default API 26+ (`java.nio.file`) filesystem implementation.
 *
 * The temp file contents are fsync'ed, then moved over the target with
 * `ATOMIC_MOVE + REPLACE_EXISTING` within the same directory. There is intentionally NO
 * non-atomic fallback: if the filesystem rejects an atomic move the write fails explicitly.
 *
 * Limitation: the parent directory is NOT fsync'ed after the rename. `java.nio` offers no
 * portable way to fsync a directory on Android API 26 (`android.system.Os` is Android-only and
 * not unit-testable on the JVM). Hence the rename's metadata durability across sudden power
 * loss is not guaranteed; after such an event either the old or the new file may be observed.
 * No absolute durability claim is made.
 */
internal object NioVaultFileOps : VaultFileOps {
    override fun createTempFile(baseDir: File, prefix: String): File =
        Files.createTempFile(baseDir.toPath(), prefix, ".tmp").toFile()

    override fun writeAndSync(file: File, data: ByteArray) {
        FileOutputStream(file).use { output ->
            output.write(data)
            output.flush()
            output.fd.sync()
        }
    }

    override fun atomicMove(source: File, target: File) {
        Files.move(
            source.toPath(),
            target.toPath(),
            StandardCopyOption.ATOMIC_MOVE,
            StandardCopyOption.REPLACE_EXISTING
        )
    }
}

/**
 * Stores encrypted credential envelopes inside app-private no-backup directory.
 * Filenames are SHA-256 hashes of [CredentialRef] so alias values never touch filesystem paths.
 */
internal class FileVaultStorage(
    private val baseDir: File,
    private val fileOps: VaultFileOps = NioVaultFileOps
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
        var temp: File? = null
        try {
            temp = fileOps.createTempFile(baseDir, "${target.name}.")
            fileOps.writeAndSync(temp, data)
            fileOps.atomicMove(temp, target)
        } catch (ex: VaultOperationException) {
            throw ex
        } catch (ex: AtomicMoveNotSupportedException) {
            // Never fall back to a non-atomic replace; the target is left untouched.
            throw VaultOperationException(
                "Atomic file replacement is not supported by this filesystem; credential was not modified",
                ex
            )
        } catch (ex: Exception) {
            throw VaultOperationException("Failed to write vault file atomically", ex)
        } finally {
            if (temp != null && temp.exists()) {
                runCatching { temp.delete() }
            }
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
