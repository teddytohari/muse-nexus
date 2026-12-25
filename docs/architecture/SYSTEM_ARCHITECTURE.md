# MUSE NEXUS — System Architecture

**Versi:** 1.0 (Stage 2 Draft)  
**Target Platform:** Android (`minSdk = 26`, `targetSdk = 35`, `compileSdk = 36` — diusulkan untuk konfirmasi pengguna)  
**Pola Utama:** Local-First, Clean Architecture, Unidirectional Data Flow (UDF), Provider-Agnostic

---

## 1. Evaluasi Pendekatan Arsitektur

| Pendekatan | Kelebihan | Kekurangan | Keputusan |
|---|---|---|---|
| **A. Native Android Kotlin + Jetpack Compose + Platform-Independent Core** | Hemat RAM & APK, integrasi Keystore/Lifecycle/`onTrimMemory` terbaik, selaras dengan keputusan ratifikasi [DECISIONS.md](../../project/DECISIONS.md), SDK terpasang di Remote Agent (`/opt/android-sdk`). | Ekspansi iOS/Web nanti membutuhkan klien terpisah (meski domain Kotlin bisa dimigrasi ke KMP). | **DIPILIH** |
| **B. React Native / Expo** | Lintas platform Android/iOS, skill `vercel-react-native-skills` tersedia. | Overhead JS bridge/Hermes + ukuran bundle lebih besar; bertentangan dengan keputusan ratifikasi Kotlin + Compose. | Ditolak |
| **C. Android + Multi-WebView Wrapper** | Bisa membuka web UI provider tanpa API key. | Boros RAM (~150–400 MB+), risiko bocor cookie/sesi, rapuh terhadap perubahan DOM, potensi melanggar ToS. | Ditolak untuk inti MVP (hanya dievaluasi di P2 jika perlu) |

---

## 2. Diagram Arsitektur Sistem

```mermaid
flowchart TB
    UI["Jetpack Compose UI (Material 3)"]
    VM["ViewModels / State Holders (StateFlow + UDF)"]
    ORCH["Runtime Orchestrator (Chat, Broadcast, Task Chain)"]
    SCHED["ResourceBudgetScheduler (Semaphore + onTrimMemory)"]
    DOM["Core Domain (Entities, Contracts, State Machine, Policies)"]
    REG["Provider & Capability Registry"]
    ADAPT["Provider Adapters (HTTP/SSE via OkHttp)"]
    DATA["Local Data Layer (Room / SQLite + DataStore)"]
    SEC["Security Layer (Android Keystore SecretVault + RedactingLogger)"]
    NET["External Official APIs / Gateways / Local Ollama"]

    UI --> VM
    VM --> ORCH
    VM --> DATA
    ORCH --> SCHED
    ORCH --> DOM
    ORCH --> REG
    ORCH --> DATA
    REG --> ADAPT
    ADAPT --> SEC
    ADAPT --> NET
    DATA --> SEC
    DOM -. "pure Kotlin contract" .-> ADAPT
    DOM -. "pure Kotlin contract" .-> DATA
```

---

## 3. Aliran Data Utama

### A. Single-Agent Chat Streaming
1. Pengguna mengirim pesan dari `ChatScreen` → `ChatViewModel`.
2. `Orchestrator` menyimpan pesan user (`status = SENT_LOCAL`) & membuat entitas `ExecutionRun` (`status = QUEUED`) ke Room **sebelum** request jaringan dimulai.
3. `ResourceBudgetScheduler` memberikan slot eksekusi.
4. `ProviderRegistry` mengambil adapter & capability berdasarkan `providerId`; `SecretVault` menyuplai API key hanya ke memori request tersebut.
5. Adapter membuka koneksi HTTP SSE (OkHttp) dengan timeout eksplisit & mengirim `StreamEvent` (`Started`, `TextDelta`, `Usage`, `Completed`, `Failed`, `Canceled`).
6. UI memperbarui state secara ter-throttle (mis. buffer `50 ms` agar Compose tidak melakukan recomposition berlebihan pada RAM 6 GB).
7. Final text, status, latensi, dan token (jika ada) di-commit ke Room. Jika pengguna menekan **Stop**, `CoroutineScope` membatalkan call OkHttp segera dan status menjadi `CANCELED` dengan teks parsial tetap tersimpan secara jujur (ditandai `incomplete`).

### B. Broadcast (Fan-Out Terkontrol)
1. Pengguna memilih 2+ profil Agent & mengirim satu prompt.
2. `Orchestrator` membuat 1 `BroadcastRun` dan N `AgentRunItem` (`QUEUED`) di dalam satu transaksi DB.
3. `ResourceBudgetScheduler` membatasi eksekusi paralel (`maxConcurrency`, default `2`, turun ke `1` bila `onTrimMemory(RUNNING_LOW)`).
4. Setiap `AgentRunItem` berjalan independen; error satu provider tidak membatalkan item lain.
5. Bila proses mati (*process death*), saat app dibuka kembali item berstatus `RUNNING`/`STREAMING` diubah menjadi `INTERRUPTED` (bukan otomatis mengirim ulang guna mencegah duplikasi biaya!). Pengguna melihat tombol **Retry Item** eksplisit.

### C. Task Chain (Linear & Durable)
1. Pengguna mendefinisikan urutan 1..N langkah (`TaskChainTemplate`).
2. Saat dijalankan, `ChainRun` menyimpan snapshot definisi langkah agar perubahan template di tengah jalan tidak merusak run aktif.
3. Sebelum menjalankan langkah `k+1`, `HandoffBuilder` memeriksa panjang output langkah `k` terhadap batas konteks/karakter yang dikonfigurasi. Jika melebihi batas, status berhenti di `AWAITING_TRUNCATION_APPROVAL` dan menampilkan peringatan eksplisit (**tidak pernah memotong diam-diam**).
4. Jika langkah `k` gagal, status chain berhenti di `FAILED` pada langkah `k`; langkah `k+1` tetap `BLOCKED_BY_PREVIOUS_FAILURE`. Pengguna dapat melakukan **Retry Step k** tanpa mengulang langkah `1..k-1`.

---

## 4. Manajemen Resource untuk Perangkat Android RAM 6 GB

| Mekanisme | Desain | Tujuan |
|---|---|---|
| **Adaptive Concurrency** | `Semaphore` global di `ResourceBudgetScheduler`: default `2` stream simultan, opsi pengguna `1`–`3`, paksa turun ke `1` saat menerima sinyal `TRIM_MEMORY_RUNNING_MODERATE` / `RUNNING_LOW` atau mode *Battery Saver*. | Mencegah OOM & overheat. |
| **Streaming Backpressure & Throttling** | Pengumpulan chunk teks (`TextDelta`) melalui buffer singkat (`~50 ms`) sebelum update `StateFlow` dan persist periodik (bukan setiap token ke SQLite). | Mengurangi GC churn, I/O flash, dan jank UI. |
| **Lazy Initialization** | Klien OkHttp, Room DB, dan `SecretVault` diinisialisasi saat pertama kali dibutuhkan (bukan di `Application.onCreate()`). | Mempercepat cold start (`< 2.0 dtk`). |
| **Bounded In-Memory History** | Pesan chat panjang di-paging menggunakan Room/Paging atau windowing terbatas; tidak memuat seluruh riwayat percakapan ke RAM sekaligus. | Menjaga RSS `< 150 MB` saat idle. |
| **No Persistent Background Service** | Tidak ada foreground service permanen. Hanya aktif selama layar terbuka (dan opsional `WorkManager` di P1 untuk tugas terjadwal). | Menghemat baterai & patuh kebijakan Android 14+. |
| **Minimal Dependencies** | Satu HTTP stack (OkHttp + `kotlinx.serialization`) untuk seluruh adapter; hindari bundel banyak SDK vendor besar. | Menjaga APK release `< 20 MB`. |

---

## 5. Penanganan Konektivitas, Error, & Observabilitas

- **Offline-first reading:** Semua riwayat, agent, preset, dan log tetap tersedia tanpa koneksi.
- **Error taxonomy terpadu:** Seluruh adapter memetakan exception HTTP/IO/JSON ke `NormalizedProviderError` (kode, kategori, `retryable`, `httpStatus`, `sanitizedMessage`, `recoveryHint`).
- **Tanpa Silent Failure:** Tidak ada `catch (e: Exception) {}` kosong. Setiap kegagalan eksekusi ditampilkan di UI dan dicatat ke `ExecutionEventLog` dengan redaksi secret.
- **Observabilitas lokal:** Layar diagnostic/about ringan menampilkan versi build, jumlah run aktif/antrean, dan status provider terakhir **tanpa** mengirim telemetri ke server eksternal.

---

## 6. Strategi Evolusi ke Desktop & Web

- Modul `:core-domain` dan kontrak `:provider-adapters` ditulis **tanpa** import `android.*`.
- Di P2, bila klien desktop/web dimulai, `:core-domain` dapat dipindahkan ke Kotlin Multiplatform (`commonMain`) tanpa mengubah UI Android atau kontrak bisnis.
