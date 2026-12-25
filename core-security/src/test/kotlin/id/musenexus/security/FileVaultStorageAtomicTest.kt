package id.musenexus.security

import id.musenexus.domain.model.CredentialRef
import id.musenexus.domain.security.VaultOperationException
import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class FileVaultStorageAtomicTest {

    private lateinit var tempDir: File

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("muse-nexus-atomic-test").toFile()
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    private fun remainingTempFiles(): List<File> =
        tempDir.listFiles().orEmpty().filter { it.name.endsWith(".tmp") }

    @Test
    fun replacingExistingCredentialUpdatesCiphertextAndCleansUpTempFile() {
        val storage = FileVaultStorage(tempDir)
        val ref = CredentialRef("atomic_replace_ref")
        val oldCipher = byteArrayOf(1, 2, 3, 4, 5)
        val newCipher = byteArrayOf(9, 8, 7, 6, 5, 4)

        storage.writeCiphertext(ref, oldCipher)
        assertArrayEquals(oldCipher, storage.readCiphertext(ref))
        assertTrue(remainingTempFiles().isEmpty())

        storage.writeCiphertext(ref, newCipher)
        assertArrayEquals(newCipher, storage.readCiphertext(ref))
        assertTrue(remainingTempFiles().isEmpty())
    }

    @Test
    fun failureDuringTempWritePreservesOldCiphertextAndCleansUpTempFile() {
        val ref = CredentialRef("atomic_write_fail_ref")
        val oldCipher = byteArrayOf(10, 20, 30, 40)
        val newCipher = byteArrayOf(99, 98, 97, 96)

        val initialStorage = FileVaultStorage(tempDir)
        initialStorage.writeCiphertext(ref, oldCipher)

        val failingOps = object : VaultFileOps {
            override fun createTempFile(baseDir: File, prefix: String): File =
                NioVaultFileOps.createTempFile(baseDir, prefix)

            override fun writeAndSync(file: File, data: ByteArray) {
                file.writeBytes(data.copyOf(2)) // simulate partial write crash
                throw IOException("simulated disk failure before commit")
            }

            override fun atomicMove(source: File, target: File) = NioVaultFileOps.atomicMove(source, target)
        }

        val failingStorage = FileVaultStorage(tempDir, failingOps)
        assertThrowsVaultOp { failingStorage.writeCiphertext(ref, newCipher) }

        assertArrayEquals(oldCipher, initialStorage.readCiphertext(ref))
        assertTrue(remainingTempFiles().isEmpty())
    }

    @Test
    fun failureBeforeCommitMovePreservesOldCiphertextAndCleansUpTempFile() {
        val ref = CredentialRef("atomic_move_fail_ref")
        val oldCipher = byteArrayOf(11, 22, 33, 44)
        val newCipher = byteArrayOf(55, 66, 77, 88)

        val initialStorage = FileVaultStorage(tempDir)
        initialStorage.writeCiphertext(ref, oldCipher)

        var targetStillExistedWhenMoveAttempted = false
        val failingMoveOps = object : VaultFileOps {
            override fun createTempFile(baseDir: File, prefix: String): File =
                NioVaultFileOps.createTempFile(baseDir, prefix)

            override fun writeAndSync(file: File, data: ByteArray) =
                NioVaultFileOps.writeAndSync(file, data)

            override fun atomicMove(source: File, target: File) {
                targetStillExistedWhenMoveAttempted = target.exists()
                throw IOException("simulated move failure")
            }
        }

        val failingStorage = FileVaultStorage(tempDir, failingMoveOps)
        assertThrowsVaultOp { failingStorage.writeCiphertext(ref, newCipher) }

        assertTrue(targetStillExistedWhenMoveAttempted)
        assertArrayEquals(oldCipher, initialStorage.readCiphertext(ref))
        assertTrue(remainingTempFiles().isEmpty())
    }

    @Test
    fun atomicMoveUnsupportedFailsExplicitlyPreservesOldAndCleansUpTempFile() {
        val ref = CredentialRef("atomic_unsupported_ref")
        val oldCipher = byteArrayOf(1, 3, 5, 7)
        val newCipher = byteArrayOf(2, 4, 6, 8)

        val initialStorage = FileVaultStorage(tempDir)
        initialStorage.writeCiphertext(ref, oldCipher)

        var moveAttempts = 0
        var targetPresentAtMove = false
        val unsupportedOps = object : VaultFileOps {
            override fun createTempFile(baseDir: File, prefix: String): File =
                NioVaultFileOps.createTempFile(baseDir, prefix)

            override fun writeAndSync(file: File, data: ByteArray) =
                NioVaultFileOps.writeAndSync(file, data)

            override fun atomicMove(source: File, target: File) {
                moveAttempts++
                targetPresentAtMove = target.exists()
                throw AtomicMoveNotSupportedException(source.path, target.path, "not supported")
            }
        }

        val storage = FileVaultStorage(tempDir, unsupportedOps)
        val ex = try {
            storage.writeCiphertext(ref, newCipher)
            throw AssertionError("Expected VaultOperationException")
        } catch (e: VaultOperationException) {
            e
        }

        assertEquals(1, moveAttempts) // no second (non-atomic) replacement attempt
        assertTrue(targetPresentAtMove)
        assertTrue(ex.cause is AtomicMoveNotSupportedException)
        assertTrue(ex.message.orEmpty().contains("not supported"))
        assertFalse(ex.message.orEmpty().contains(tempDir.path))
        assertArrayEquals(oldCipher, initialStorage.readCiphertext(ref))
        assertTrue(remainingTempFiles().isEmpty())
    }

    @Test
    fun atomicMoveUnsupportedForFingerprintPreservesOldAndCleansUp() {
        val ref = CredentialRef("atomic_unsupported_fp_ref")
        val initialStorage = FileVaultStorage(tempDir)
        initialStorage.writeFingerprint(ref, "••••1111")

        val unsupportedOps = object : VaultFileOps {
            override fun createTempFile(baseDir: File, prefix: String): File =
                NioVaultFileOps.createTempFile(baseDir, prefix)

            override fun writeAndSync(file: File, data: ByteArray) =
                NioVaultFileOps.writeAndSync(file, data)

            override fun atomicMove(source: File, target: File) {
                throw AtomicMoveNotSupportedException(source.path, target.path, "not supported")
            }
        }

        assertThrowsVaultOp { FileVaultStorage(tempDir, unsupportedOps).writeFingerprint(ref, "••••2222") }
        assertEquals("••••1111", initialStorage.readFingerprint(ref))
        assertTrue(remainingTempFiles().isEmpty())
    }

    @Test
    fun vaultFileOpsExposesNoNonAtomicReplaceOperation() {
        val names = VaultFileOps::class.java.declaredMethods.map { it.name }.toSet()
        assertEquals(setOf("createTempFile", "writeAndSync", "atomicMove"), names)
    }

    @Test
    fun fingerprintReplacementAlsoUsesAtomicPathWithoutTempLeak() {
        val storage = FileVaultStorage(tempDir)
        val ref = CredentialRef("atomic_fp_ref")
        storage.writeFingerprint(ref, "••••1111")
        storage.writeFingerprint(ref, "••••2222")

        assertEquals("••••2222", storage.readFingerprint(ref))
        assertTrue(remainingTempFiles().isEmpty())
        assertFalse(tempDir.listFiles().orEmpty().any { it.name.contains("atomic_fp_ref") })
    }

    private fun assertThrowsVaultOp(block: () -> Unit) {
        try {
            block()
            throw AssertionError("Expected VaultOperationException")
        } catch (_: VaultOperationException) {
            // expected
        }
    }
}
