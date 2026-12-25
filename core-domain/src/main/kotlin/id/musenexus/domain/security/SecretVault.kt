package id.musenexus.domain.security

import id.musenexus.domain.model.CredentialRef

sealed class SecretVaultException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

class SecretNotFoundException(val credentialRef: CredentialRef) :
    SecretVaultException("Secret not found for alias '${credentialRef.value}'")

/**
 * Open base error for vault infrastructure failures so platform modules (e.g., `:core-security`)
 * can declare specific subtypes such as key-invalidation errors.
 * Subclasses must never include raw secret material in messages, causes, or `toString()`.
 */
open class VaultOperationException(message: String, cause: Throwable? = null) :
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
 *
 * Security obligations for all implementations:
 * 1. Wipe/zero any temporary [CharArray] secret buffer (`fill('\u0000')`) in a `finally` block
 *    immediately after [withSecret] finishes or throws (and clear decrypted byte buffers similarly).
 * 2. Do not retain unnecessary copies of secrets in fields, caches, or collections.
 * 3. Never include secret contents in logs, exceptions, or `toString()` representations.
 *
 * Callers passing [CharArray] to [put] should also wipe their input buffer after [put] returns.
 * When a downstream library (e.g., OkHttp header builders in Batch 3) strictly requires `String`,
 * construct it only at the network-call boundary and do not store it.
 */
interface SecretVault {
    suspend fun put(credentialRef: CredentialRef, secret: CharArray)
    suspend fun getFingerprint(credentialRef: CredentialRef): String?
    suspend fun <T> withSecret(credentialRef: CredentialRef, block: suspend (secret: CharArray) -> T): T
    suspend fun delete(credentialRef: CredentialRef)
    suspend fun exists(credentialRef: CredentialRef): Boolean
}
