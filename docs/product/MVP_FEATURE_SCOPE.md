# MUSE NEXUS — MVP Feature Scope

**Versi:** 1.0 (Stage 2 Draft)  
**Basis Prioritas:** Realistis dibangun oleh Remote Agents dan diuji pada **satu HP Android RAM 6 GB** tanpa ADB/emulator wajib.

---

## 1. Kriteria Penentuan Scope MVP

Sebuah fitur hanya masuk **MVP (Release 0.1)** apabila memenuhi keempat syarat:
1. Memberikan nilai inti multi-provider / multi-agent secara nyata (bukan placeholder).
2. Dapat diuji secara otomatis (unit/contract test di JVM) **dan** secara manual di HP Android RAM 6 GB.
3. Tidak memperbesar attack surface secara signifikan (tanpa WebView cookie, VPN native, shell bridge, atau server eksternal wajib).
4. Tidak melebihi anggaran memori/baterai perangkat RAM 6 GB.

---

## 2. Pemetaan Fitur per Fase

### A. MVP — Release 0.1 (Harus Ada, Terukur & Stabil)

| ID | Fitur | Alasan Masuk MVP | Batas Resource / Guardrail |
|---|---|---|---|
| MVP-01 | **App Shell & Navigasi Jetpack Compose** | Fondasi UI ringan, modern, responsif. | 4 tab utama (Chat, Agents/Run, Providers, Settings/Inbox). |
| MVP-02 | **API Key Vault (Android Keystore)** | Syarat mutlak keamanan BYOK. | Hanya 1 kunci master per app via Keystore; nilai key di-mask, zero plaintext log. |
| MVP-03 | **Provider Registry & Capability Registry** | Memecahkan blind spot lintas-kompetitor #1. | Minimal 2 adapter resmi terkualifikasi + capability badge dinamis. |
| MVP-04 | **Adapter Resmi #1 & #2** (usulan: OpenAI GPT & Google Gemini; Anthropic Claude sebagai adapter #3 bila waktu & test key tersedia) | Memenuhi keputusan ratifikasi `DECISIONS.md` (≥2 adapter lulus conformance test). | Streaming SSE/HTTP via OkHttp/Ktor tanpa library SDK vendor berat. |
| MVP-05 | **Connection Test & Model Picker** | Menghindari *false setup success* saat API key salah/model tidak tersedia. | Timeout eksplisit (15 dtk), tampilkan error terklasifikasi (401/403/404/429/network). |
| MVP-06 | **Profil Agent Lokal** | Abstraksi peran, model, system prompt, parameter aman. | Tanpa batas slot buatan yang membingungkan; batas *runtime aktif* diatur scheduler. |
| MVP-07 | **Single-Agent Chat Streaming** | Alur kerja harian inti + pengujian adapter. | Dukungan Stop/Cancel, retry manual, status jujur, token usage jika tersedia. |
| MVP-08 | **Broadcast Ringan** | Nilai pembeda multi-provider. | Default konkurensi `2` (opsi `1`–`3`), per-agent state, isolated failure, no auto-duplicate. |
| MVP-09 | **Task Chain Dasar (Linear)** | Nilai pembeda multi-agent tanpa kompleksitas DAG penuh. | Maks 5 langkah di MVP (bisa diperluas); handoff inspector; peringatan truncation eksplisit; persist DB per langkah. |
| MVP-10 | **Local Event & Token Log** | Transparansi penggunaan tanpa angka fiktif. | Hanya hitung event lokal + token dari respons provider; `N/A` jika kosong. |
| MVP-11 | **Prompt Presets Lokal** | Produktivitas cepat di layar HP. | CRUD lokal sederhana, simpan template dengan variabel `{{input}}`. |
| MVP-12 | **Export/Import Pengaturan (Non-Secret)** | Portabilitas konfigurasi aman antar-build saat pengujian. | JSON berversi; validasi skema; **wajib** mengecualikan API key & secret. |
| MVP-13 | **Export/Share Percakapan (Markdown/JSON)** | Pengguna dapat membackup/membaca hasil di luar app. | Sanitasi metadata sensitif; tanpa upload cloud otomatis. |

### B. P1 — Pasca-MVP (Release 0.2 — Ekspansi Provider & Guarded Automation)

| ID | Fitur | Syarat Masuk sebelum Dikerjakan |
|---|---|---|
| P1-01 | **Adapter Anthropic Claude** (jika belum masuk MVP) | Conformance test lulus & disposable test key tersedia. |
| P1-02 | **Adapter OpenRouter & LiteLLM** | Preset OpenAI-compatible + handling metadata provider/cost opsional. |
| P1-03 | **Adapter Ollama & Custom Provider** | Keamanan cleartext opt-in khusus host lokal/LAN (mencegah kebocoran HTTP publik). |
| P1-04 | **Adapter Vikey** | **Wajib** verifikasi dokumentasi resmi endpoint, autentikasi, model list, dan streaming terlebih dahulu (**status saat ini: U**). |
| P1-05 | **Decision Inbox Lanjutan + Auto Approve Terbatas** | Audit trail immutable; default tetap OFF; hanya aturan konfirmasi in-app yang disetujui eksplisit. |
| P1-06 | **Scheduled Task / Pengingat Lokal (WorkManager)** | Pengungkapan jujur keterbatasan Android Doze mode; tidak menjanjikan eksekusi eksak detik. |
| P1-07 | **Skill Package Manager (Untrusted `SKILL.md`)** | Validasi skema, SHA-256 provenance, trust level (`Unverified`/`Reviewed`), sanitasi prompt injection warning, rollback. |
| P1-08 | **Encrypted Vault Backup (Opsional)** | Desain recovery key, rotasi, dan uji restore terisolasi (berbasis Argon2id/PBKDF2 + AES-GCM). |
| P1-09 | **App Lock (BiometricPrompt)** | Integrasi opsional `androidx.biometric` tanpa menyimpan kredensial sendiri. |
| P1-10 | **Resource Monitor Sederhana** | Tampilkan status antrean, penggunaan heap app, dan peringatan bila perangkat *low-memory* (`onTrimMemory`). |

### C. P2 — Masa Depan (Release 0.3+)

| ID | Fitur | Catatan |
|---|---|---|
| P2-01 | **MCP Hub Client (Remote/User-Owned Endpoint)** | Menggunakan panduan `mcp-builder`; wajib TLS, per-tool scoped grant, expiry, dan redact secrets. |
| P2-02 | **Multi-Agent Debate / Consensus dengan Dissent Log** | Mengatasi blind spot #3: jangan sembunyikan ketidaksepakatan antar-model; simpan bukti & sumber. |
| P2-03 | **Voice Notes Lokal** | Hanya jika ada kebutuhan kuat; izin mikrofon eksplisit, penyimpanan lokal, tombol hapus permanen. |
| P2-04 | **Cloud / Self-Hosted Sync (Opt-in)** | End-to-end encrypted; WebDAV atau server milik pengguna. |
| P2-05 | **Isolated WebView Session Adapter (Hanya Jika Diperlukan)** | Hanya setelah audit ToS provider, versi Android WebView, isolasi cookie/storage, dan dampak RAM 6 GB disetujui. |
| P2-06 | **Klien Desktop / Web** | Menggunakan ulang modul `core-domain` & `provider-adapters` Kotlin Multiplatform (bila diputuskan migrasi KMP). |

### D. Out of Scope (Ditolak untuk Arsitektur Saat Ini)

- Bypass CAPTCHA, rate limit, autentikasi, atau lisensi pihak ketiga.
- Penyalinan kode dari repositori kompetitor tanpa verifikasi lisensi & commit-to-binary.
- VPN/WireGuard bawaan di dalam app utama (lebih aman & hemat resource memakai app WireGuard resmi / VPN sistem Android).
- Fake audio call room yang menyerupai panggilan AI sungguhan tanpa jalur audio nyata.
- Shell bridge / remote execution langsung dari perangkat mobile ke mesin lain tanpa sandbox & threat model terpisah.
- Auto-approve global tanpa batas & tanpa log audit.

---

## 3. Perbandingan Anggaran Beban Perangkat (RAM 6 GB)

| Keputusan Scope | Dampak Memori / APK / Baterai | Keputusan |
|---|---|---|
| Tanpa embedded Chromium / multi-WebView warm slots | Menghemat ~150–400 MB RAM & mencegah OOM | **Dipilih untuk MVP** |
| Native HTTP/SSE client ringan (OkHttp) dibanding banyak vendor SDK | Menghemat ~8–15 MB APK & menyeragamkan timeout/redaction | **Dipilih untuk MVP** |
| Konkurensi Broadcast default `2` (adaptif turun ke `1` saat `onTrimMemory`) | Mencegah lonjakan CPU/baterai/network socket | **Dipilih untuk MVP** |
| Tanpa native WireGuard `.so` | Menghemat APK & menghindari kompleksitas izin `VpnService` | **Dipilih untuk MVP** |
| Tanpa background foreground-service permanen | Ramah baterai & sesuai kebijakan Android 14+ | **Dipilih untuk MVP** |

---

## 4. Ringkasan Scope MVP dalam Satu Kalimat

> **MVP 0.1 MUSE NEXUS** = Aplikasi Android Kotlin/Compose *local-first* dengan **API Key Vault terenkripsi**, **Capability Registry**, **minimal 2 adapter provider resmi yang lulus conformance test**, **chat streaming**, **Broadcast terkontrol (2–3+ agent, konkurensi terbatas)**, **Task Chain linear durable (maks 5 langkah)**, **analitik lokal jujur**, dan **export/import non-secret**.
