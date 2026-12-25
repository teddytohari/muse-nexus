# MUSE NEXUS — Development Roadmap

**Versi:** 1.0 (Stage 2 Draft)  
**Aturan Batch:** Satu modul per batch. Tidak ada batch baru sebelum build, test, diff check, dan commit batch sebelumnya selesai (lihat Master Directive §6 & §8).

---

## 1. Alur Tahapan Besar

```mermaid
flowchart LR
    S1["Stage 1: Audit & Exit Gaps"] --> S2["Stage 2: Arsitektur & Review Pengguna"]
    S2 --> B0["Batch 0: Repo & Build Skeleton"]
    B0 --> B1["Batch 1: Core Domain & State Machine"]
    B1 --> B2["Batch 2: Data Layer & Keystore Vault"]
    B2 --> B3["Batch 3: Provider Adapters & Conformance"]
    B3 --> B4["Batch 4: Runtime Orchestrator"]
    B4 --> B5["Batch 5: Compose UI MVP"]
    B5 --> B6["Batch 6: QA & Android 6GB Testing"]
    B6 --> R0["Release 0.1 MVP"]
    R0 --> P1["Phase P1: Gateways, Ollama, Skills, Inbox"]
    P1 --> P2["Phase P2: MCP, Debate, Sync, Optional Desktop"]
```

---

## 2. Rincian Fase & Gerbang Keluar (Exit Gates)

### Fase 0 — Prasyarat Stage 1 & Approval Stage 2 (Saat Ini)
- **Status:** Stage 2 sedang diusulkan (branch `dev/stage2-design`).
- **Tindakan yang Dibutuhkan Sebelum Kode:**
  1. Pengguna mereview dan menyetujui 11 dokumen Stage 2.
  2. Pengguna mengonfirmasi: `minSdk` (rekomendasi `26`), **2 provider MVP pertama**, dan apakah audit dinamis MuseHub (`PRO_FEATURE_TEST_MATRIX.md` / `BETA_FEATURE_TEST_MATRIX.md`) tetap dijalani terpisah atau paralel.
  3. Verifikasi dokumentasi resmi endpoint/auth/terms untuk 2 provider MVP terpilih.
- **Gerbang:** Persetujuan eksplisit pengguna di chat.

### Batch 0 — Scaffold Proyek Android Multi-Module & CI Dasar
- **Tujuan:** Membuat kerangka Gradle Kotlin DSL, `gradle/libs.versions.toml`, modul kosong sesuai [MODULE_ARCHITECTURE.md](../architecture/MODULE_ARCHITECTURE.md), `.gitignore`, dan workflow CI build/test tanpa logika bisnis.
- **Build Target (Remote Agent):** `gradle check` + `assembleDebug` berhasil menggunakan `/opt/android-sdk` (JDK 21).
- **Acceptance Criteria:**
  - Struktur modul bersih (`:core-domain`, `:core-data`, `:core-security`, `:provider-adapters`, `:app-android`).
  - Zero secret ter-commit.
  - Tidak ada dependency yang tidak dibutuhkan.
- **Risiko:** Versi AGP/Kotlin/Gradle wrapper perlu disesuaikan dengan cache & jaringan VM Remote Agent.

### Batch 1 — `:core-domain` (Model, Kontrak, State Machine, Resource Policy)
- **Tujuan:** Mengimplementasikan entitas domain, `ProviderAdapter` contract, `ProviderCapabilities`, `TaskChainStateMachine`, `BroadcastSchedulerPolicy`, dan redaction helper (murni Kotlin JVM, tanpa dependency Android).
- **Skill Utama:** `test-driven-development`, `verification-before-completion`.
- **Acceptance Criteria:**
  - Unit test JVM lulus 100% untuk seluruh transisi state (termasuk failure, cancel, truncation, resume, idempotency).
  - Zero import `android.*`.

### Batch 2 — `:core-security` & `:core-data` (Keystore Vault, Room DB, Export/Import)
- **Tujuan:** Menyimpan API key terenkripsi dengan Android Keystore, skema Room + migrasi awal, repositori lokal, serta serializer JSON export/import non-secret.
- **Skill Utama:** `test-driven-development`, `verification-before-completion`.
- **Acceptance Criteria:**
  - Schema Room diekspor & teruji migrasi v1.
  - Test membuktikan redaction logger dan pengecualian API key dari export JSON.
  - Test validasi impor menolak skema rusak atau field tak dikenal yang berbahaya.

### Batch 3 — `:provider-adapters` (HTTP/SSE Engine + 2 Adapter Resmi Terkualifikasi)
- **Tujuan:** Membangun klien OkHttp + parser SSE + mapper error terstandar, lalu mengimplementasikan **2 adapter resmi MVP** (usulan: OpenAI GPT & Google Gemini) lengkap dengan *conformance test suite* berbasis `MockWebServer`.
- **Acceptance Criteria:**
  - Lulus seluruh conformance test: auth header, streaming delta, cancel mid-stream, 401/403/404/429/5xx, timeout, JSON rusak, missing usage metadata.
  - Tidak ada hardcode key atau respons palsu di kode produksi.

### Batch 4 — Orchestrator Runtime (Chat, Broadcast, Task Chain Durable)
- **Tujuan:** Menghubungkan `:core-domain`, `:core-data`, dan `:provider-adapters` ke eksekutor coroutine dengan `Semaphore` resource budget, `onTrimMemory` hook, dan persistensi *per-step* tahan *process death*.
- **Acceptance Criteria:**
  - Simulasi *cancel* & *crash-recovery* di unit/integration test tidak menyebabkan duplikasi kirim atau input langkah palsu.

### Batch 5 — `:app-android` UI (Jetpack Compose MVP)
- **Tujuan:** Membangun seluruh layar pada [UI_UX_SCREEN_MAP.md](../architecture/UI_UX_SCREEN_MAP.md) dengan Material 3, state lengkap (`Loading`, `Empty`, `Error`, `Streaming`, `Offline`, `Unsupported`), dan aksesibilitas dasar.
- **Skill Utama:** `frontend-design` / `theme-factory` (konsep visual), `verification-before-completion`.
- **Catatan Skill:** `vercel-react-native-skills` **tidak dipakai** karena stack adalah Kotlin + Jetpack Compose.
- **Acceptance Criteria:**
  - Compose compile & debug/release build berhasil (R8 aktif pada release).
  - Ukuran APK release tercatat & ditinjau terhadap target `< 20 MB`.

### Batch 6 — QA Menyeluruh & Uji Perangkat Android RAM 6 GB
- **Tujuan:** Menjalankan seluruh regresi otomatis di Remote Agent + checklist manual oleh pengguna pada HP Android RAM 6 GB dengan *disposable test API keys*.
- **Acceptance Criteria:**
  - Tidak ada bug `Critical` atau `High` yang terbuka.
  - Seluruh hasil manual didokumentasikan (model HP, versi Android, waktu cold start, perkiraan RAM/smoothness, hasil uji force-stop).
  - Tag rilis `v0.1.0-mvp`.

---

## 3. Peta Jalan Pasca-MVP (P1 & P2)

| Fase | Fokus Utama | Prasyarat Masuk |
|---|---|---|
| **P1-A** | Adapter **Anthropic Claude** + **OpenRouter** + **LiteLLM** | MVP `v0.1.0` stabil & tidak ada bug kritis terbuka. |
| **P1-B** | Adapter **Ollama** & **Custom Provider** + **Vikey** | Dokumentasi resmi Vikey terverifikasi; kebijakan cleartext LAN opt-in disetujui. |
| **P1-C** | **Decision Inbox**, Auto Approve terbatas (off default + audit), **Biometric Lock** | Review security atas aturan persetujuan. |
| **P1-D** | **Skill Manager (`SKILL.md` untrusted)**, **Encrypted Vault Backup**, **WorkManager Scheduling** | Spesifikasi recovery key & hash provenance selesai. |
| **P2** | **MCP Hub** (`mcp-builder`), **Multi-Agent Debate + Dissent Log**, **Optional Sync**, evaluasi **WebView Isolated Adapter** / **Desktop Client** | Audit ToS provider, threat model baru, & uji beban RAM 6 GB. |

---

## 4. Ritme Kolaborasi Mobile-First (Remote Agent ↔ Pengguna)

Karena pengguna hanya memiliki satu HP Android RAM 6 GB (tanpa ADB/workstation wajib):
1. **Remote Agent mengerjakan:** Desain, kode per batch, unit/contract/Robolectric test, build Gradle (`assembleDebug` / `assembleRelease`), lint, secret scan, dan laporan diff ringkas.
2. **Pengguna melakukan:** Review ringkasan & diff dari Antigravity Mobile, menyetujui merge ke `main`, mengunduh APK uji (via GitHub Actions artifact atau release privat), lalu menguji skenario perangkat nyata dengan test API key dan melaporkan log/tangkapan layar jika ada bug.
3. **Jika bug ditemukan:** Hentikan batch fitur baru, catat menggunakan format bug Directive §7, reproduksi → root cause → fix terkecil → regression test → verifikasi ulang build.
