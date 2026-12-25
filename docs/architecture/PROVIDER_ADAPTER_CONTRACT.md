# MUSE NEXUS — Provider Adapter Contract

**Versi:** 1.0 (Stage 2 Draft)  
**Catatan:** Contoh kode Kotlin di dokumen ini adalah **spesifikasi kontrak arsitektur**, bukan implementasi file `.kt`. Tidak ada kode produksi yang ditulis sebelum Stage 2 disetujui.

---

## 1. Prinsip Adapter & Capability Registry

Sesuai Master Directive §3:
- Jangan mengasumsikan seluruh provider memiliki API, autentikasi, format request, streaming, dan kapabilitas yang sama.
- Pisahkan konfigurasi provider dari business logic.
- Jangan hardcode API key atau endpoint rahasia.
- Seluruh provider harus mendeklarasikan **kemampuan nyata** melalui `ProviderCapabilities` agar UI & orchestrator dapat melakukan *graceful degradation* (mis. menyembunyikan opsi vision/tool calling jika tidak didukung).

---

## 2. Cakupan Provider & Pemetaan Tipe Adapter

| Provider | Kategori | `adapterType` | Format Protokol | Fase | Status Verifikasi Dokumen Resmi |
|---|---|---|---|---|---|
| **OpenAI GPT** | Official API | `OPENAI` | Chat Completions / Responses REST + SSE | MVP (usulan #1) | **U** — Perlu verifikasi final endpoint & model ID sebelum Batch 3 |
| **Google Gemini** | Official API | `GEMINI` | Gemini REST API + SSE (`streamGenerateContent`) | MVP (usulan #2) | **U** — Perlu verifikasi final header/auth query & streaming sebelum Batch 3 |
| **Anthropic Claude** | Official API | `ANTHROPIC` | Messages API + SSE (`anthropic-version` header) | MVP/P1 (usulan #3) | **U** — Perlu verifikasi versi header & event SSE sebelum implementasi |
| **OpenRouter** | API Gateway | `OPENROUTER` | OpenAI-compatible + header opsional atribusi | P1 | **U** — Perlu verifikasi usage/cost metadata |
| **LiteLLM** | API Gateway | `LITELLM` | OpenAI-compatible proxy (URL user) | P1 | **U** — Bergantung versi server user |
| **Vikey** | API Gateway | `VIKEY` | **Belum diverifikasi** | P1 (Gated) | **U** — **Dilarang** mengimplementasikan sebelum dokumentasi resmi endpoint/auth/streaming diverifikasi |
| **Ollama** | Local / Custom | `OLLAMA` | Ollama REST (`/api/chat`, NDJSON stream) atau `/v1/chat/completions` | P1 | **U** — Perlu uji jaringan LAN & cleartext opt-in |
| **Custom Provider** | Local / Custom | `CUSTOM_OPENAI_COMPAT` | OpenAI-compatible user-configured | P1 | **C** — Capability bersifat conservative opt-in |

> **Aturan Kejujuran Teknis:** Tidak ada adapter yang boleh dilabeli `VERIFIED` di UI sebelum lulus `ProviderConformanceSuite` (mock HTTP) dan minimal 1 uji koneksi nyata (*disposable test key*) yang terdokumentasi.

---

## 3. Spesifikasi Kontrak Typed Interface (`:core-domain`)

```kotlin
package id.musenexus.domain.provider

enum class AdapterType {
    OPENAI, GEMINI, ANTHROPIC, OPENROUTER, LITELLM, VIKEY, OLLAMA, CUSTOM_OPENAI_COMPAT
}

enum class AuthScheme {
    BEARER_TOKEN,          // Authorization: Bearer <key>
    X_API_KEY_HEADER,      // x-api-key: <key> (mis. Anthropic)
    GEMINI_API_KEY_HEADER, // x-goog-api-key: <key> (hindari key di query string jika API mendukung header)
    CUSTOM_HEADER,         // Header name dari konfigurasi user
    NONE_LOCAL             // Khusus local Ollama tanpa auth
}

data class ProviderCapabilities(
    val supportsStreaming: Boolean,
    val supportsSystemPrompt: Boolean,
    val supportsModelListing: Boolean,
    val supportsToolCalling: Boolean,
    val supportsVisionInput: Boolean,
    val reportsUsageMetadata: Boolean,
    val supportsReasoningTokens: Boolean,
    val supportsTemperature: Boolean,
    val maxContextTokensKnown: Int? = null
)

data class ProviderConfig(
    val id: String,
    val displayName: String,
    val adapterType: AdapterType,
    val baseUrl: String,
    val authScheme: AuthScheme,
    val customAuthHeaderName: String? = null,
    val credentialRef: String?,          // Pointer ke SecretVault, BUKAN plaintext key
    val allowCleartextLocal: Boolean = false,
    val connectTimeoutMs: Long = 15_000,
    val readTimeoutMs: Long = 60_000,
    val declaredCapabilities: ProviderCapabilities
)

data class ChatMessage(
    val role: MessageRole, // SYSTEM, USER, ASSISTANT
    val content: String
)

data class GenerationRequest(
    val idempotencyKey: String,
    val modelId: String,
    val messages: List<ChatMessage>,
    val systemPrompt: String? = null,
    val temperature: Double? = null,
    val maxOutputTokens: Int? = null,
    val stream: Boolean = true
)

data class TokenUsage(
    val inputTokens: Int?,
    val outputTokens: Int?,
    val totalTokens: Int?,
    val source: UsageSource // REPORTED_BY_PROVIDER | UNAVAILABLE
)

data class ModelInfo(
    val id: String,
    val displayName: String,
    val contextWindowTokens: Int? = null,
    val capabilitiesOverride: ProviderCapabilities? = null
)

sealed interface StreamEvent {
    data class Started(val providerRequestId: String? = null) : StreamEvent
    data class TextDelta(val text: String) : StreamEvent
    data class ReasoningDelta(val text: String) : StreamEvent // Opsional bila adapter mendukung
    data class UsageReported(val usage: TokenUsage) : StreamEvent
    data class Completed(
        val finishReason: FinishReason, // STOP, LENGTH, CONTENT_FILTER, TOOL_CALL, UNKNOWN
        val usage: TokenUsage
    ) : StreamEvent
    data class Failed(val error: NormalizedProviderError) : StreamEvent
}

interface ProviderAdapter {
    val adapterType: AdapterType
    val authScheme: AuthScheme
    val defaultCapabilities: ProviderCapabilities

    suspend fun testConnection(
        config: ProviderConfig,
        apiKey: String?
    ): ConnectionTestResult

    suspend fun listModels(
        config: ProviderConfig,
        apiKey: String?
    ): Result<List<ModelInfo>>

    fun streamChat(
        config: ProviderConfig,
        apiKey: String?,
        request: GenerationRequest
    ): Flow<StreamEvent>
}
```

### Kontrak `SecretVault` (Abstraksi di `:core-domain`, Implementasi di `:core-security`)

```kotlin
interface SecretVault {
    suspend fun put(credentialRef: CredentialRef, secret: CharArray)
    suspend fun getFingerprint(credentialRef: CredentialRef): String? // mis. "••••a1b2"
    suspend fun <T> withSecret(credentialRef: CredentialRef, block: suspend (secret: CharArray) -> T): T
    suspend fun delete(credentialRef: CredentialRef)
    suspend fun exists(credentialRef: CredentialRef): Boolean
}
```

> **Kewajiban keamanan:** Implementasi wajib membersihkan buffer `CharArray` sementara (`fill('\u0000')`) di blok `finally` segera setelah callback selesai atau gagal, tidak menyimpan salinan secret yang tidak diperlukan, dan tidak pernah memasukkan secret ke log/exception/`toString()`. Zeroization JVM tetap *best-effort* (bukan jaminan mutlak terhadap seluruh salinan memori GC/OS).

---

## 4. Taksonomi Error Terstandar (`NormalizedProviderError`)

```kotlin
enum class ProviderErrorCategory {
    AUTHENTICATION,     // 401, API key kosong/tidak valid
    AUTHORIZATION,      // 403, model/region tidak diizinkan
    RATE_LIMITED,       // 429, kuota/RPM tercapai
    MODEL_NOT_FOUND,    // 404, ID model salah atau tidak tersedia
    INVALID_REQUEST,    // 400/422, parameter tidak didukung
    CONTEXT_EXCEEDED,   // Prompt melampaui context window provider
    TIMEOUT,            // Connect/read timeout
    NETWORK_UNAVAILABLE,// DNS, no internet, TLS failure
    SERVER_ERROR,       // 500–599
    PARSE_ERROR,        // Respons/SSE JSON tidak sesuai kontrak
    CANCELED,           // Dibatalkan oleh pengguna
    UNKNOWN
}

data class NormalizedProviderError(
    val category: ProviderErrorCategory,
    val httpStatus: Int? = null,
    val providerErrorCode: String? = null,
    val sanitizedMessage: String,  // Wajib sudah diredaksi dari API key/header!
    val retryable: Boolean,
    val retryAfterSeconds: Long? = null,
    val recoveryHint: String       // Pesan aksi konkret untuk pengguna
)
```

---

## 5. Penanganan Perbedaan Antar-Provider (Ringkasan Adaptasi)

1. **System prompt placement:** Sebagian provider memakai pesan `role: system`, sebagian field tingkat atas (`system` / `systemInstruction`). `RequestMapper` masing-masing adapter menangani ini tanpa bocor ke `core-domain`.
2. **Auth header & query hygiene:** Utamakan autentikasi lewat **HTTP header** (bukan URL query parameter) agar key tidak tercatat di proxy/URL log. Jika suatu API mewajibkan query param, interceptor redaksi wajib menghapus nilai param tersebut dari log/error.
3. **Streaming framing:** Mendukung baik `SSE` (`data: ...\n\n` dengan sentinel `[DONE]` atau event type khusus) maupun `NDJSON` (untuk Ollama lokal) lewat parser terpisah.
4. **Usage metadata:** Banyak endpoint streaming hanya mengirim token usage di chunk terakhir (atau butuh flag khusus). Jika tidak dikirim, adapter **wajib** mengembalikan `TokenUsage(null, null, null, UsageSource.UNAVAILABLE)`.
5. **Custom/Gateway base URL safety:** Normalisasi trailing slash, cegah redirect otomatis ke host berbeda yang membawa header autentikasi (`followRedirects = false` untuk request ber-credential atau strip `Authorization` lintas origin).
6. **Non-streaming fallback:** Jika `supportsStreaming == false`, adapter tetap memakai kontrak `Flow<StreamEvent>` dengan memancarkan satu `TextDelta` lalu `Completed`.

---

## 6. Conformance Test Contract (Wajib Sebelum Adapter Dinyatakan DONE)

Setiap adapter **wajib** lulus suite uji otomatis berbasis `MockWebServer`:
1. `testConnection`: sukses `200`, gagal `401`, gagal timeout.
2. `listModels`: parsing model list normal & graceful fallback jika `supportsModelListing == false`.
3. `streamChat` sukses: urutan event `Started` → 1..N `TextDelta` → `Completed` (dan verifikasi concatenation teks persis).
4. `streamChat` tanpa usage metadata → mengembalikan `UsageSource.UNAVAILABLE` (bukan `0` palsu).
5. `streamChat` dibatalkan di tengah stream → koneksi tertutup segera, tidak ada exception tidak tertangani.
6. Error mapping: `400`, `401`, `403`, `404`, `429` (dengan `Retry-After`), `500`, JSON malformed, disconnect mid-stream.
7. Secret redaction check: pastikan string API key uji **tidak pernah** muncul di `sanitizedMessage`, event log, atau stacktrace yang diekspos ke UI.
8. Cross-origin redirect check: API key **tidak** ikut terkirim jika server mencoba `302` ke domain lain.
