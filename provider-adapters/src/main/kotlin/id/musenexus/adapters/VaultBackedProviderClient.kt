package id.musenexus.adapters

import id.musenexus.domain.provider.AuthScheme
import id.musenexus.domain.provider.ConnectionTestResult
import id.musenexus.domain.provider.GenerationRequest
import id.musenexus.domain.provider.ModelInfo
import id.musenexus.domain.provider.NormalizedProviderError
import id.musenexus.domain.provider.ProviderConfig
import id.musenexus.domain.provider.ProviderErrorCategory
import id.musenexus.domain.provider.StreamEvent
import id.musenexus.domain.security.SecretNotFoundException
import id.musenexus.domain.security.SecretVault
import id.musenexus.domain.security.VaultOperationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * Facade invoking registered provider adapters using short-lived `CharArray` credentials
 * retrieved through [SecretVault.withSecret].
 *
 * Security notes:
 * - Never stores credentials in fields or caches.
 * - `SecretVault.withSecret` clears its `CharArray` buffer in `finally` after each call/stream closes.
 * - OkHttp header builders require `String`, so conversion happens only at the HTTP boundary
 *   (best-effort lifetime minimization on the JVM, not absolute zeroization).
 */
class VaultBackedProviderClient(
    private val registry: ProviderAdapterRegistry,
    private val secretVault: SecretVault
) {

    suspend fun testConnection(config: ProviderConfig): ConnectionTestResult {
        val registered = registry.get(config.id)
            ?: return ConnectionTestResult.Failure(unknownProviderError(config.id.value))
        val adapter = registered.adapter

        return try {
            withConfigSecret(config) { secretChars ->
                if (adapter is CharArrayAwareProviderAdapter) {
                    adapter.testConnectionWithSecret(config, secretChars)
                } else {
                    withTransientString(secretChars) { apiKey ->
                        adapter.testConnection(config, apiKey)
                    }
                }
            } ?: ConnectionTestResult.Failure(missingCredentialError())
        } catch (_: SecretNotFoundException) {
            ConnectionTestResult.Failure(missingCredentialError())
        } catch (_: VaultOperationException) {
            ConnectionTestResult.Failure(vaultFailureError())
        }
    }

    suspend fun listAndMergeModels(config: ProviderConfig): Result<ModelDiscoveryResult> {
        val registered = registry.get(config.id)
            ?: return Result.failure(ProviderAdapterException(unknownProviderError(config.id.value)))
        val adapter = registered.adapter

        val listResult: Result<List<ModelInfo>> = try {
            withConfigSecret(config) { secretChars ->
                if (adapter is CharArrayAwareProviderAdapter) {
                    adapter.listModelsWithSecret(config, secretChars)
                } else {
                    withTransientString(secretChars) { apiKey ->
                        adapter.listModels(config, apiKey)
                    }
                }
            } ?: return Result.failure(ProviderAdapterException(missingCredentialError()))
        } catch (ex: SecretNotFoundException) {
            return Result.failure(ProviderAdapterException(missingCredentialError()))
        } catch (ex: VaultOperationException) {
            return Result.failure(ProviderAdapterException(vaultFailureError()))
        }

        return listResult.map { discovered ->
            registry.mergeDiscoveredModels(config.id, discovered)
        }
    }

    fun streamChat(
        config: ProviderConfig,
        request: GenerationRequest
    ): Flow<StreamEvent> = flow {
        val registered = registry.get(config.id)
        if (registered == null) {
            emit(StreamEvent.Failed(unknownProviderError(config.id.value)))
            return@flow
        }

        val adapter = registered.adapter
        try {
            val invoked = withConfigSecret(config) { secretChars ->
                if (adapter is CharArrayAwareProviderAdapter) {
                    adapter.streamChatWithSecret(config, secretChars, request).collect { emit(it) }
                } else {
                    withTransientString(secretChars) { apiKey ->
                        adapter.streamChat(config, apiKey, request).collect { emit(it) }
                    }
                }
                true
            }
            if (invoked == null) {
                emit(StreamEvent.Failed(missingCredentialError()))
            }
        } catch (_: SecretNotFoundException) {
            emit(StreamEvent.Failed(missingCredentialError()))
        } catch (_: VaultOperationException) {
            emit(StreamEvent.Failed(vaultFailureError()))
        }
    }

    private suspend fun <T> withConfigSecret(
        config: ProviderConfig,
        block: suspend (CharArray?) -> T
    ): T? {
        if (config.authScheme == AuthScheme.NONE_LOCAL) {
            return block(null)
        }
        val ref = config.credentialRef ?: return null
        return secretVault.withSecret(ref) { secretChars ->
            block(secretChars)
        }
    }

    private inline fun <T> withTransientString(secretChars: CharArray?, block: (String?) -> T): T =
        block(secretChars?.let { String(it) })

    private fun unknownProviderError(providerId: String): NormalizedProviderError = NormalizedProviderError(
        category = ProviderErrorCategory.INVALID_REQUEST,
        providerErrorCode = "UNKNOWN_PROVIDER",
        sanitizedMessage = "Provider '$providerId' belum terdaftar di registry.",
        retryable = false,
        recoveryHint = "Periksa konfigurasi provider yang dipilih."
    )

    private fun missingCredentialError(): NormalizedProviderError = NormalizedProviderError(
        category = ProviderErrorCategory.AUTHENTICATION,
        providerErrorCode = "MISSING_CREDENTIAL",
        sanitizedMessage = "API key belum ditemukan di Vault.",
        retryable = false,
        recoveryHint = "Simpan API key provider melalui pengaturan Vault."
    )

    private fun vaultFailureError(): NormalizedProviderError = NormalizedProviderError(
        category = ProviderErrorCategory.AUTHENTICATION,
        providerErrorCode = "VAULT_ERROR",
        sanitizedMessage = "Gagal membaca API key dari Vault terenkripsi.",
        retryable = false,
        recoveryHint = "Simpan ulang API key di Vault atau periksa status keamanan perangkat."
    )
}
