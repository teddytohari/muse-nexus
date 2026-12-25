package id.musenexus.security

import android.content.Context
import id.musenexus.domain.model.CredentialRef
import id.musenexus.domain.security.SecretFingerprint
import id.musenexus.domain.security.SecretNotFoundException
import id.musenexus.domain.security.SecretVault
import id.musenexus.domain.security.VaultOperationException
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Thread-safe concrete [SecretVault] backed by AES-256-GCM authenticated encryption
 * and private non-backed-up file storage.
 *
 * Note: Clearing [CharArray] and intermediate byte buffers is performed best-effort in `finally`
 * blocks. JVM garbage collection and OS paging do not allow absolute zeroization guarantees.
 */
class DefaultSecretVault internal constructor(
    private val keyProvider: VaultKeyProvider,
    private val cryptoEngine: AesGcmCryptoEngine,
    private val storage: VaultStorage,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : SecretVault {

    private val mutex = Mutex()

    override suspend fun put(credentialRef: CredentialRef, secret: CharArray) {
        require(secret.isNotEmpty()) { "Secret must not be empty" }
        val localCopy = secret.copyOf()
        try {
            val fingerprint = SecretFingerprint.mask(localCopy)
            withContext(ioDispatcher) {
                mutex.withLock {
                    val masterKey = keyProvider.getOrCreateMasterKey()
                    val envelope = cryptoEngine.encrypt(masterKey, credentialRef, localCopy)
                    storage.writeCiphertext(credentialRef, envelope)
                    storage.writeFingerprint(credentialRef, fingerprint)
                }
            }
        } finally {
            localCopy.fill('\u0000')
        }
    }

    override suspend fun getFingerprint(credentialRef: CredentialRef): String? =
        withContext(ioDispatcher) {
            mutex.withLock {
                if (!storage.exists(credentialRef)) return@withLock null
                storage.readFingerprint(credentialRef)
            }
        }

    override suspend fun <T> withSecret(
        credentialRef: CredentialRef,
        block: suspend (secret: CharArray) -> T
    ): T {
        val decrypted: CharArray = withContext(ioDispatcher) {
            mutex.withLock {
                val encoded = storage.readCiphertext(credentialRef)
                    ?: throw SecretNotFoundException(credentialRef)
                val masterKey = keyProvider.getOrCreateMasterKey()
                cryptoEngine.decrypt(masterKey, credentialRef, encoded)
            }
        }
        return try {
            block(decrypted)
        } finally {
            decrypted.fill('\u0000')
        }
    }

    override suspend fun delete(credentialRef: CredentialRef) {
        withContext(ioDispatcher) {
            mutex.withLock {
                storage.delete(credentialRef)
            }
        }
    }

    override suspend fun exists(credentialRef: CredentialRef): Boolean =
        withContext(ioDispatcher) {
            mutex.withLock {
                storage.exists(credentialRef)
            }
        }

    override fun toString(): String = "DefaultSecretVault(redacted)"
}

/**
 * Factory for creating the production Android Keystore-backed [SecretVault].
 * Stores ciphertext strictly inside [Context.getNoBackupFilesDir]/vault.
 */
object AndroidKeystoreSecretVault {
    private const val VAULT_DIR_NAME = "vault"

    fun create(context: Context): SecretVault {
        val appContext = context.applicationContext
        val vaultDir = File(appContext.noBackupFilesDir, VAULT_DIR_NAME)
        return try {
            DefaultSecretVault(
                keyProvider = AndroidKeystoreKeyProvider(),
                cryptoEngine = AesGcmCryptoEngine(useProviderGeneratedIv = true),
                storage = FileVaultStorage(vaultDir)
            )
        } catch (ex: VaultOperationException) {
            throw ex
        } catch (ex: Exception) {
            throw VaultOperationException("Failed to initialize AndroidKeystoreSecretVault", ex)
        }
    }
}
