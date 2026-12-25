package id.musenexus.domain.security

import id.musenexus.domain.model.CredentialRef

sealed class SecretVaultException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

class SecretNotFoundException(val credentialRef: CredentialRef) :
    SecretVaultException("Secret not found for alias '${credentialRef.value}'")

class VaultOperationException(message: String, cause: Throwable? = null) :
    SecretVaultException(message, cause)

/**
 * Pure helper for displaying masked credential fingerprints without leaking secrets.
 */
object SecretFingerprint {
    private const val MASK_PREFIX = "••••"
    private const val MIN_LENGTH_FOR_SUFFIX = 8
    private const val SUFFIX_LENGTH = 4

    fun mask(secret: CharArray): String {
        require(secret.isNotEmpty()) { "Secret must not be empty" }
        return if (secret.size >= MIN_LENGTH_FOR_SUFFIX) {
            val suffix = String(secret, secret.size - SUFFIX_LENGTH, SUFFIX_LENGTH)
            "$MASK_PREFIX$suffix"
        } else {
            MASK_PREFIX
        }
    }
}

/**
 * Dependency-inverted contract for secret storage.
 * Concrete Android Keystore AES-256-GCM implementation resides in :core-security.
 */
interface SecretVault {
    suspend fun put(credentialRef: CredentialRef, secret: CharArray)
    suspend fun getFingerprint(credentialRef: CredentialRef): String?
    suspend fun <T> withSecret(credentialRef: CredentialRef, block: suspend (secret: String) -> T): T
    suspend fun delete(credentialRef: CredentialRef)
    suspend fun exists(credentialRef: CredentialRef): Boolean
}
