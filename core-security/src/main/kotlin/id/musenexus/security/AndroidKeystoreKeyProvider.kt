package id.musenexus.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import id.musenexus.domain.security.VaultOperationException
import java.security.KeyStore
import java.security.ProviderException
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * Manages a single hardware-backed (when available) AES-256-GCM master key in AndroidKeyStore.
 * Uses a constant alias so user input can never inject or hijack Keystore aliases.
 */
internal class AndroidKeystoreKeyProvider : VaultKeyProvider {

    override fun isKeyAvailable(): Boolean = runCatching {
        val keyStore = loadKeyStore()
        keyStore.containsAlias(MASTER_KEY_ALIAS)
    }.getOrDefault(false)

    override fun getOrCreateMasterKey(): SecretKey {
        try {
            val keyStore = loadKeyStore()
            val existing = keyStore.getKey(MASTER_KEY_ALIAS, null)
            if (existing != null) {
                return existing as? SecretKey
                    ?: throw VaultOperationException("Keystore alias does not hold a SecretKey")
            }
            return generateMasterKey()
        } catch (ex: KeyPermanentlyInvalidatedException) {
            throw VaultKeyInvalidatedException("Master vault key was permanently invalidated", ex)
        } catch (ex: VaultOperationException) {
            throw ex
        } catch (ex: ProviderException) {
            throw VaultOperationException("Android Keystore provider error while accessing master key", ex)
        } catch (ex: Exception) {
            throw VaultOperationException("Unable to access Android Keystore master key", ex)
        }
    }

    private fun loadKeyStore(): KeyStore =
        KeyStore.getInstance(ANDROID_KEYSTORE_PROVIDER).apply {
            load(null)
        }

    private fun generateMasterKey(): SecretKey {
        val keyGenerator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            ANDROID_KEYSTORE_PROVIDER
        )
        val spec = KeyGenParameterSpec.Builder(
            MASTER_KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(KEY_SIZE_BITS)
            .setRandomizedEncryptionRequired(true)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    companion object {
        const val ANDROID_KEYSTORE_PROVIDER = "AndroidKeyStore"
        const val MASTER_KEY_ALIAS = "id.musenexus.vault.master.v1"
        private const val KEY_SIZE_BITS = 256
    }
}
