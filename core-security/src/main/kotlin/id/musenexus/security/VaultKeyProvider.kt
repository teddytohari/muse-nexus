package id.musenexus.security

import id.musenexus.domain.security.VaultOperationException
import javax.crypto.SecretKey

/**
 * Raised when the Android Keystore master key was permanently invalidated (e.g., OS security change).
 */
class VaultKeyInvalidatedException(
    message: String,
    cause: Throwable? = null
) : VaultOperationException(message, cause)

interface VaultKeyProvider {
    fun getOrCreateMasterKey(): SecretKey
    fun isKeyAvailable(): Boolean
}
