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

> **Catatan:** Selama Stage 2, direktori kode (`core-*`, `provider-adapters`, `app-android`) **belum dibuat** sampai pengguna menyetujui rancangan ini.

---

## 2. Grafik Ketergantungan Antar-Modul

```mermaid
flowchart TD
    APP[":app-android"]
    RT[":core-runtime"]
    ADAPT[":provider-adapters"]
    DATA[":core-data"]
    SEC[":core-security"]
    DOM[":core-domain"]

    APP --> RT
    APP --> DATA
    APP --> SEC
    APP --> ADAPT
    APP --> DOM

    RT --> DOM
    RT --> DATA
    RT --> ADAPT

    ADAPT --> DOM
    ADAPT --> SEC
    DATA --> DOM
    DATA --> SEC
    SEC --> DOM
```

### Aturan Ketergantungan Ketat (Enforced by Gradle)
1. `:core-domain` **tidak boleh** bergantung pada modul lain atau Android SDK.
2. `:provider-adapters` **tidak boleh** bergantung pada `:core-data` atau `:app-android` (provider terisolasi dari DB & UI).
3. `:core-data` **tidak boleh** bergantung pada `:provider-adapters` atau `:app-android`.
4. `:core-security` menyediakan interface `SecretVault` (dideklarasikan di `:core-domain`) sehingga adapter dan repository tidak perlu mengetahui detail Android Keystore saat unit test di JVM.
5. `:app-android` hanya menjadi *composition root* (manual DI / Hilt — lihat keputusan di §4) dan lapisan presentasi Compose.

---

## 3. Tanggung Jawab per Modul

| Modul | Jenis | Tanggung Jawab Utama | Batasan (Tidak Boleh Ada) |
|---|---|---|---|
| `:core-domain` | Kotlin JVM Library | Entity & Value Objects, `ProviderAdapter` contract, `ProviderCapabilities`, `StreamEvent`, `NormalizedProviderError`, `SecretVault` interface, `TaskChainStateMachine`, `HandoffBuilder`, `RedactionPolicy`, `UsageSource`, `DecisionPolicy`. | Import `android.*`, OkHttp, Room, Compose, hardcoded API key. |
| `:core-security` | Android Library | `AndroidKeystoreSecretVault`, enkripsi AES-256-GCM lokal, `RedactingLogger` implementation, validator skema URL/cleartext opt-in. | Log plaintext secret, hardcode passphrase/salt statis, storage kredensial di `SharedPreferences` biasa. |
| `:core-data` | Android Library | Skema Room (`NexusDatabase`), DAOs, migrasi eksplisit, `DataStore` preferensi non-secret, repository impl, `SettingsExporter`/`SettingsImporter` (non-secret JSON berversi), `ConversationExporter`. | Pemanggilan HTTP ke provider, penyertaan API key dalam export, fallback destructive migration di release. |
| `:provider-adapters` | Kotlin JVM Library (dengan OkHttp) | `SseLineParser`, `HttpClientFactory` (timeout + redirect guard + redaction interceptor), `ProviderRegistryImpl`, adapter per provider (satu package per provider), `ProviderConformanceSuite` (test fixture berbasis `MockWebServer`). | Logika UI, penyimpanan DB langsung, *fake response* di source set `main` (hanya di `test`). |
| `:core-runtime` | Kotlin JVM / Coroutines | `ResourceBudgetScheduler` (`Semaphore` + hook memory pressure), `ChatExecutionService`, `BroadcastExecutor`, `TaskChainExecutor`, `StartupRecoveryCoordinator` (tandai `RUNNING` → `INTERRUPTED` saat restart). | Direct Android `Context` (gunakan abstraksi `MemoryPressureSource` agar testable di JVM). |
| `:app-android` | Android Application | `NexusApplication`, DI wiring, `MainActivity`, Navigation Compose, Material 3 theme, 4 area layar utama + detail modal, `ComponentCallbacks2` adapter → `MemoryPressureSource`, `res/values` + `res/values-in`. | Business logic berat di `@Composable`, pemanggilan jaringan langsung dari ViewModel tanpa orchestrator. |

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
