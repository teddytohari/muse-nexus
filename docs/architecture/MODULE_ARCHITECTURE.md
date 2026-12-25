# MUSE NEXUS — Module Architecture

**Versi:** 1.0 (Stage 2 Draft)  
**Tujuan:** Menjaga kode tetap modular, testable, bebas *giant files*, dan selaras dengan struktur yang direkomendasikan di [MOBILE_WORKFLOW.md](../../antigravity/MOBILE_WORKFLOW.md).

---

## 1. Struktur Direktori Repository Target (Pasca-Approval)

```text
muse-nexus/
  audit/                       # Dipertahankan (Stage 1 audit docs)
  antigravity/                 # Dipertahankan (workflow & Stage 1 prompt)
  project/                     # Dipertahankan (decisions & exit criteria)
  testing/                     # Dipertahankan (Stage 1 test matrices)
  docs/
    product/                   # PRD, MVP Scope, Competitor Matrix, Roadmap
    architecture/              # Dokumen arsitektur Stage 2
    security/                  # Threat model & audit laporan keamanan (berikutnya)
    bugs/                      # Catatan bug terstruktur (Directive §7)
  gradle/
    libs.versions.toml         # Version catalog terpusat
  core-domain/                 # Pure Kotlin JVM (zero android.* dependency)
  core-security/               # Android Keystore vault, crypto, redaction impl
  core-data/                   # Room DB, DAO, DataStore, repositories, JSON export
  provider-adapters/           # OkHttp SSE engine + adapter per provider + conformance suite
  core-runtime/                # Orchestrator, ResourceBudgetScheduler, TaskChainRunner
  app-android/                 # Jetpack Compose UI, ViewModels, DI, Navigation, Manifest
  tools/                       # Skrip validasi (secret scan, APK size check)
  .github/
    workflows/                 # CI: gradle check, assembleDebug, secret scan
```

> **Catatan Status:** Direktori scaffold modul (`core-*`, `provider-adapters`, `app-android`) telah dibuat pada **Batch 0** (`dev/batch-0-scaffold`); implementasi logika bisnis, vault, database, dan provider adapter belum dimulai.

---

## 2. Grafik Ketergantungan Antar-Modul

Sesuai `build.gradle.kts` aktual pada Batch 0:

```mermaid
flowchart TD
    APP[":app-android"]
    RT[":core-runtime (JVM)"]
    ADAPT[":provider-adapters (JVM)"]
    DATA[":core-data (Android)"]
    SEC[":core-security (Android)"]
    DOM[":core-domain (JVM)"]

    APP --> RT
    APP --> DATA
    APP --> SEC
    APP --> ADAPT
    APP --> DOM

    RT --> DOM
    RT --> ADAPT

    ADAPT --> DOM
    DATA --> DOM
    DATA --> SEC
    SEC --> DOM
```

### Aturan Ketergantungan Ketat (Enforced by Gradle)
1. `:core-domain` **tidak boleh** bergantung pada modul lain atau Android SDK.
2. Modul pure Kotlin JVM (`:core-domain`, `:provider-adapters`, `:core-runtime`) **tidak boleh** bergantung pada modul Android library (`:core-security`, `:core-data`) agar seluruh logika inti & adapter tetap testable di JVM.
3. `:provider-adapters` hanya bergantung pada `:core-domain` (terisolasi dari `:core-security`, `:core-data`, dan `:app-android`).
4. `:core-runtime` hanya bergantung pada `:core-domain` dan `:provider-adapters` (mengakses repository & vault lewat interface di `:core-domain`).
5. `:core-data` bergantung pada `:core-domain` dan `:core-security`; **tidak boleh** bergantung pada `:provider-adapters`, `:core-runtime`, atau `:app-android`.
6. `:core-security` mengimplementasikan interface `SecretVault` (dideklarasikan di `:core-domain`) dan hanya bergantung pada `:core-domain`.
7. `:app-android` menjadi *composition root* (manual DI `AppContainer`) yang menyambungkan implementasi Android (`:core-security`, `:core-data`) ke kontrak JVM (`:core-domain`, `:provider-adapters`, `:core-runtime`) serta lapisan presentasi Compose.

---

## 3. Tanggung Jawab per Modul

| Modul | Jenis | Tanggung Jawab Utama | Batasan (Tidak Boleh Ada) |
|---|---|---|---|
| `:core-domain` | Kotlin JVM Library | Entity & Value Objects, `ProviderAdapter` contract, `ProviderCapabilities`, `StreamEvent`, `NormalizedProviderError`, `SecretVault` interface, repository interfaces, `TaskChainStateMachine`, `HandoffBuilder`, `RedactionPolicy`, `UsageSource`, `DecisionPolicy`. | Import `android.*`, OkHttp, Room, Compose, hardcoded API key. |
| `:core-security` | Android Library | `AndroidKeystoreSecretVault`, enkripsi AES-256-GCM lokal, `RedactingLogger` implementation, validator skema URL/cleartext opt-in. | Log plaintext secret, hardcode passphrase/salt statis, storage kredensial di `SharedPreferences` biasa. |
| `:core-data` | Android Library | Skema Room (`NexusDatabase`), DAOs, migrasi eksplisit, `DataStore` preferensi non-secret, repository impl, `SettingsExporter`/`SettingsImporter` (non-secret JSON berversi), `ConversationExporter`. | Pemanggilan HTTP ke provider, penyertaan API key dalam export, fallback destructive migration di release. |
| `:provider-adapters` | Kotlin JVM Library (dengan OkHttp) | `SseLineParser`, `HttpClientFactory` (timeout + redirect guard + redaction interceptor), `ProviderRegistryImpl`, adapter per provider (satu package per provider), `ProviderConformanceSuite` (test fixture berbasis `MockWebServer`). | Import `android.*`, dependensi ke `:core-security`/`:core-data`, logika UI, *fake response* di source set `main` (hanya di `test`). |
| `:core-runtime` | Kotlin JVM / Coroutines | `ResourceBudgetScheduler` (`Semaphore` + hook memory pressure), `ChatExecutionService`, `BroadcastExecutor`, `TaskChainExecutor`, `StartupRecoveryCoordinator` (tandai `RUNNING` → `INTERRUPTED` saat restart). | Direct Android `Context` atau dependensi ke `:core-data`/`:core-security` (gunakan interface di `:core-domain` agar testable di JVM). |
| `:app-android` | Android Application | `NexusApplication`, DI wiring (`AppContainer`), `MainActivity`, Navigation Compose, Material 3 theme, 4 area layar utama + detail modal, `ComponentCallbacks2` adapter → `MemoryPressureSource`, `res/values` (ID default) + `res/values-en` (EN). | Business logic berat di `@Composable`, pemanggilan jaringan langsung dari ViewModel tanpa orchestrator. |

---

## 4. Keputusan Dependency Injection & Library Minimal

Untuk menjaga waktu build cepat dan APK kecil pada lingkungan Remote Agent + HP RAM 6 GB:
- **DI:** Gunakan **manual constructor injection (`AppContainer`)** pada MVP 0.1 agar build cepat (tanpa KSP/kapt overhead Hilt/Dagger tambahan) dan graph ketergantungan terlihat jelas. Dapat dievaluasi ulang jika jumlah layar & modul membesar di P1/P2.
- **Database:** Room (dengan KSP, export schema aktif).
- **Preferences:** Jetpack DataStore Preferences (non-secret).
- **Serialization:** `kotlinx.serialization-json` (satu parser di seluruh aplikasi; lebih ringan daripada Gson + Moshi campuran).
- **Networking:** OkHttp 4.x (ringan, SSE mudah diimplementasi dengan `ResponseBody.source()`, mudah diuji dengan `MockWebServer`).
- **Async:** Kotlin Coroutines + `Flow`.
- **UI:** Jetpack Compose + Material 3 + Navigation Compose.

---

## 5. Aturan Kebersihan Kode & Ukuran File

- **No giant files:** Target file sumber `< 300–400` baris; pecah parser/mapper/screen state ke file fokus tersendiri.
- **Satu provider = satu package:** Mis. `adapters/openai/`, `adapters/gemini/`, `adapters/anthropic/` berisi `Adapter`, `RequestMapper`, `ResponseMapper`, `ModelDefaults`.
- **Strict API visibility:** Gunakan `internal` secara default di dalam modul; hanya ekspos kontrak yang diperlukan modul pemanggil.
- **Single source of truth untuk dependency:** Seluruh versi library didefinisikan di `gradle/libs.versions.toml` dengan alasan jelas untuk setiap dependency baru.
