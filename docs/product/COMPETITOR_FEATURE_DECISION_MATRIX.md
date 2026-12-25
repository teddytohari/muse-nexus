# MUSE NEXUS — Competitor Feature Decision Matrix

**Versi:** 1.0 (Stage 2 Draft)  
**Sumber Bukti:** [COMPETITOR_EVIDENCE_REGISTER.md](../../audit/COMPETITOR_EVIDENCE_REGISTER.md) dan [MUSEHUB_3.7.0_STATIC_AUDIT.md](../../audit/MUSEHUB_3.7.0_STATIC_AUDIT.md).

## Legenda Evidence & Keputusan

- **Label Bukti (Stage 1):**
  - **A** = Artefak APK terinspeksi (ZIP/DEX strings/assets; **bukan** bukti perilaku runtime).
  - **B** = Sumber/README/release notes publik.
  - **C** = Inferensi/implikasi desain.
  - **U** = Belum diketahui / belum terverifikasi.
- **Keputusan MUSE NEXUS:**
  - **ADOPT (MVP)** = Dibangun ulang secara *clean-room* pada MVP 0.1.
  - **IMPROVE (MVP/P1)** = Diadopsi konsepnya dengan perbaikan arsitektur/keamanan/UX.
  - **DEFER (P1/P2)** = Ditunda sampai fondasi inti stabil.
  - **REJECT** = Tidak diadopsi.

> **Peringatan Provenance & Lisensi:**  
> - **MuseHub 3.7.0:** Repositori publik menyatakan *source code tidak dipublikasikan*. Tidak ada klaim akses source atau patching.  
> - **Multi.Agent 0.5.0 & Musenatix 1.1.3:** File `LICENSE` belum ditemukan pada audit awal → **dilarang menyalin kode**.  
> - **Muse Switcher 1.9.7, Muse Workspace beta, MuseDeck 0.3.7:** MIT terambil, namun kecocokan *commit-to-APK*, NOTICE, dan audit dependency belum selesai → MUSE NEXUS tetap memakai implementasi *clean-room*.  
> - **MuseDeck:** APK yang diinspeksi adalah `0.3.7`; fitur `0.4.0` berasal dari catatan rilis/tangkapan layar pengguna (bukan inspeksi APK `0.4.0`).

---

## 1. Profil Sumber & Cakupan 6 Aplikasi Referensi

| Produk | Versi / Artefak | Bukti Utama | Kelemahan Utama yang Dicatat |
|---|---|---|---|
| **MuseHub** | Android `3.7.0` (`sha256: 1b95...694f`) | **A** (statis; manifest biner & dynamic test belum dijalankan) | Konflik string slot Free (`3` vs `5`), kematangan beta, *false success* (Skill Transfer, Calls, Scheduled Send), keamanan key belum diaudit runtime. |
| **Muse Switcher** | `1.9.7` (`sha256: 08e7...45b5`) | **A** (string/arsip APK) + **B** (README/release notes) | Auto-approval luas berisiko; local bridge/loopback memperluas attack surface; paritas desktop/Android belum terbukti. |
| **Muse Workspace** | Beta APK (`sha256: 9324...98c8`) | **A** + **B** | Group 2–50 member memperbesar latensi & kuota; fan-out relay belum tentu penalaran paralel independen; ketergantungan WebView multi-profile. |
| **Multi.Agent** | `0.5.0` (`sha256: 4620...71d0`) | **A** + **U** (lisensi belum diverifikasi) | Ukuran APK besar; cookie import sebagai *bearer credential* berisiko; perilaku antar-provider bervariasi. |
| **Musenatix Free** | `1.1.3` (`sha256: 5aa6...31a0`) | **A** + **U** (lisensi belum diverifikasi) | *Warm slots* memakan RAM/baterai; otomasi approval butuh kebijakan granular; isolasi akun harus diuji runtime. |
| **MuseDeck** | APK `0.3.7` (`sha256: c8f2...f8bb`) + catatan `0.4.0` | **A** (`0.3.7`) + **B** (`0.4.0` notes) | VPN global vs per-akun; uji kebocoran IP/DNS diperlukan; heuristik *stuck-state* bukan ground truth. |

---

## 2. Matriks Keputusan Fitur

| Area Fitur | MuseHub 3.7.0 | Muse Switcher 1.9.7 | Muse Workspace | Multi.Agent 0.5.0 | Musenatix 1.1.3 | MuseDeck 0.3.7 / 0.4.0 | Keputusan MUSE NEXUS | Rancangan Perbaikan di MUSE NEXUS |
|---|---|---|---|---|---|---|---|---|
| **Multi-provider via API Key** | Ada — Other AIs (BETA, **A**) | Ada — presets (**B**) | Parsial (**U**) | Ada — profil (**A**) | Tidak jelas (**U**) | Parsial (**U**) | **IMPROVE (MVP)** | Jadikan jalur **utama** dengan Provider Adapter + Capability Registry + conformance test. |
| **API Key Vault lokal** | Ada — tambah key baru Pro (**A**) | Ada — backup terenkripsi (**B**) | **U** | **U** | **U** | Backup terenkripsi (**B**) | **IMPROVE (MVP)** | Gratis/inti tanpa paywall buatan; Android Keystore; masking; redaction log; auto-exclude export biasa. |
| **Broadcast / Fan-out** | Ada — sekuensial, Pro (**A**) | Ada — group chat (**A/B**) | Ada — Smart Groups 2–50 (**B**) | Ada — diskusi grup (**A**) | Ada — Muse Talk (**A**) | **U** | **IMPROVE (MVP)** | Konkurensi adaptif (default 2, aman untuk RAM 6 GB), status per-agent, kegagalan terisolasi, tanpa duplikasi. |
| **Task Chain / Relay** | Ada — Pro, potensi truncation (**A**) | Ada — handoff (**B**) | Ada — relay (**B**) | **U** | **U** | **U** | **IMPROVE (MVP)** | Persist state tiap langkah (tahan *process death*), peringatan truncation eksplisit, *handoff inspector*, pause/resume. |
| **Account/Session WebView Isolation** | Ada — Free 3 vs 5 / Pro 15 (**A**, konflik) | Ada — containers (**A/B**) | WebView multi-profile (**B**) | Ada — WebView (**A**) | Slots + warm slots (**A**) | Isolated profiles + sleep/wake (**A/B**) | **DEFER (P2)** | Hindari WebView di MVP (risiko RAM, keamanan cookie, ToS). Evaluasi hanya di P2 bila mutlak perlu. |
| **Cookie Import / Export** | **U** | **U** | **U** | Ada (**A**) | **U** | **U** | **REJECT** | Cookie adalah *bearer credential*; terlalu berisiko terhadap pencurian sesi & pelanggaran ToS. |
| **Auto Approve** | Ada — Pro, off default, scope terbatas (**A**) | Ada — berisiko luas (**B**) | Ada — approvals (**B**) | **U** | Ada — otomasi (**A**) | Manual approvals (**A/B**) | **IMPROVE (P1)** | OFF by default; MVP manual eksplisit; P1 hanya aturan granular in-app + audit trail immutable. |
| **Decision Inbox** | Ada — non-Pro (**A**) | **U** | Ada (**B**) | **U** | **U** | Ada (**B**, notes) | **ADOPT (P1)** | Kotak masuk izin terpadu dengan *Allow Once / Reject*, konteks aksi, dan alasan/target jelas. |
| **Analytics & Token Summary** | Ada — lokal 7 hari, Pro summary (**A**) | Ada — usage analytics (**B**) | Quota board (**B**) | Quota checks (**A**) | **U** | **U** | **IMPROVE (MVP)** | Tampilkan metrik lokal nyata; tandai `N/A` jika provider tidak mengirim token/biaya; jangan rekayasa angka. |
| **Prompt Presets** | Ada (**A**) | **U** | Skills/prompts (**B**) | **U** | **U** | **U** | **ADOPT (MVP)** | Preset lokal bebas batas artifisial dengan variabel template sederhana & validasi impor. |
| **Skill Catalogue / Transfer** | 213 skill + transfer tanpa bukti install (**A**) | SKILL.md (**B**) | Skills (**B**) | **U** | **U** | **U** | **IMPROVE (P1)** | Tidak menyalin 213 skill tanpa lisensi; P1 mendukung impor `SKILL.md` sebagai *untrusted data* dengan hash/provenance & tanpa klaim install palsu. |
| **MCP Hub / Plugins** | BETA (**A**) | MCP/plugin (**B**) | **U** | **U** | **U** | **U** | **DEFER (P2)** | Setelah model task stabil; wajib TLS, per-tool scoped grant, timeout, redact secret, gunakan panduan `mcp-builder`. |
| **Scheduled Send** | BETA/terbatas di Android (**A**) | **U** | Scheduling (**B**) | **U** | **U** | **U** | **DEFER (P1)** | Gunakan WorkManager dengan pengungkapan jujur atas batasan Doze mode Android. |
| **Export / Import Settings** | Kecualikan secret/session (**A**) | Encrypted backup + WebDAV (**B**) | Export (**B**) | **U** | **U** | Encrypted backup (**B**) | **IMPROVE (MVP/P1)** | MVP: JSON non-secret bervalidasi skema. P1: backup vault terenkripsi opsional dengan alur *key recovery*. |
| **VPN (WireGuard) / Proxy** | BETA — WireGuard + proxy terbatas (**A**) | Per-account proxy (**B**) | **U** | Per-account proxy (**A**) | VPN/IP checks (**A**) | WireGuard + fail-closed (**A/B**) | **REJECT (VPN bawaan)** | Risiko kebocoran DNS/IP, biaya APK, dan kompleksitas izin. Serahkan VPN ke OS/WireGuard resmi; proxy per-provider hanya dipertimbangkan P2 bila perlu. |
| **Pairing & Groups** | BETA (**A**) | Companion/relay (**B**) | **U** | **U** | **U** | **U** | **DEFER (P2)** | Membutuhkan desain entropy, expiry, replay protection, dan revokasi terlebih dahulu. |
| **Voice Notes** | BETA lokal (**A**) | **U** | **U** | **U** | **U** | **U** | **DEFER (P2)** | Bukan kebutuhan inti MVP; tambah izin mikrofon & beban storage. |
| **Calls (Local Room)** | BETA — tanpa jalur audio ke akun Muse (**A**) | **U** | **U** | **U** | **U** | **U** | **REJECT** | Menyesatkan bila diposisikan sebagai panggilan AI sungguhan; baru relevan bila API audio resmi diintegrasikan. |
| **App Lock / Privacy** | **U** | **U** | **U** | **U** | **U** | Ada (**B**) | **ADOPT (P1)** | `BiometricPrompt` opsional di P1 untuk melindungi akses ke vault dan riwayat percakapan. |
| **Floating Dock / Radar** | **U** | **U** | **U** | **U** | Floating Dock (**A**) | Agent Radar (**B**) | **DEFER (P2)** | Overlay membutuhkan izin khusus Android & memakan resource latar belakang; ganti dengan indikator status in-app yang jujur. |
| **Local Computer / Shell Bridge** | **U** | Desktop bridge (**B**) | **U** | **U** | **U** | **U** | **REJECT (Mobile)** | Attack surface terlalu tinggi untuk aplikasi Android v1. |

---

## 3. Penanganan 10 Blind Spot Lintas-Produk

| # | Blind Spot dari Stage 1 | Solusi Arsitektur MUSE NEXUS |
|---|---|---|
| 1 | Tidak ada Capability Registry terpadu | `ProviderCapabilities` terdeklarasi per adapter & diverifikasi test ([PROVIDER_ADAPTER_CONTRACT.md](../architecture/PROVIDER_ADAPTER_CONTRACT.md)). |
| 2 | Status agent tanpa trace/alasan kegagalan | State machine eksplisit + `NormalizedProviderError` dengan `retryable` & `recoveryHint`. |
| 3 | Konsensus multi-agent memicu *correlated error* | Output Broadcast ditampilkan berdampingan (*side-by-side / tabbed*); P2 *debate* wajib menyimpan *dissent log*. |
| 4 | Penggunaan resource hanya setting kosmetik | `ResourceBudgetScheduler` membatasi konkurensi & bereaksi terhadap `ComponentCallbacks2.onTrimMemory`. |
| 5 | Portabilitas session/cookie berisiko | Jalur inti pakai API Key resmi; cookie import ditolak. |
| 6 | Izin tool kurang granular | MVP tanpa eksekusi tool otomatis; P2 MCP wajib *per-tool grant + expiry + audit log*. |
| 7 | Key recovery backup kurang jelas | MVP ekspor non-secret saja; backup terenkripsi P1 disertai spesifikasi pemulihan kunci & rotasi. |
| 8 | Paritas Android/Desktop/Web mudah diklaim berlebihan | Dokumentasi eksplisit memisahkan kemampuan platform; domain contract tetap platform-independent. |
| 9 | Cost/quota sering diklaim eksak | Enum `UsageSource` (`REPORTED_BY_PROVIDER` vs `UNAVAILABLE`); tidak ada tebakan harga yang disamarkan sebagai tagihan resmi. |
| 10 | Supply-chain skill/MCP | Impor P1 memperlakukan skill sebagai *untrusted text*, menyimpan hash, asal, dan status trust. |
