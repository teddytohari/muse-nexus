# MUSE NEXUS — Product Requirements Document (PRD)

**Versi Dokumen:** 1.0 (Stage 2 Draft — Menunggu Review & Persetujuan Pengguna)  
**Status:** DRAFT  
**Target Platform Pertama:** Android (perangkat pengujian awal: RAM 6 GB)  
**Stack yang Diratifikasi:** Kotlin + Jetpack Compose (lihat [DECISIONS.md](../../project/DECISIONS.md))  
**Bahasa Implementasi Kontrak Domain:** Platform-independent Kotlin (siap untuk ekspansi desktop/web di masa depan)

> **Catatan Gerbang Stage 1:** Seluruh 12 item pada [STAGE1_EXIT_CRITERIA.md](../../project/STAGE1_EXIT_CRITERIA.md) masih berstatus belum tercentang (`[ ]`). Dokumen PRD ini menggunakan bukti statis dan metadata publik yang telah dikumpulkan dengan label **A** (artefak APK terinspeksi), **B** (sumber publik), **C** (inferensi desain), dan **U** (belum terverifikasi). Tidak ada kode produksi yang boleh ditulis sebelum dokumen Stage 2 ini disetujui dan gap Stage 1 kritis diputuskan.

---

## 1. Identitas & Visi Produk

**MUSE NEXUS** adalah aplikasi AI **multi-provider** dan **multi-agent** independen yang dibangun secara *clean-room* (local-first, provider-agnostic, modular).

### Tujuan Utama
1. Menggabungkan kemampuan terbaik dari kategori aplikasi orkestrasi multi-AI/multi-agent tanpa menyalin implementasi proprietary atau kode kompetitor yang belum lolos audit lisensi & provenance.
2. Memperbaiki kelemahan sistemik yang teridentifikasi di 6 aplikasi referensi (lihat [COMPETITOR_EVIDENCE_REGISTER.md](../../audit/COMPETITOR_EVIDENCE_REGISTER.md)), terutama: ketidakjelasan kapabilitas provider, status agent yang menyesatkan (*false success*), keamanan API key & supply-chain skill, serta boros memori/baterai.
3. Memberikan pengalaman kerja harian yang stabil, responsif, dan aman pada perangkat Android kelas menengah (RAM 6 GB).

### Prinsip Produk (Non-Negotiable)
- **Clean-room independence:** MuseHub dan kompetitor lain hanya menjadi sumber pembelajaran/pembanding. Tidak ada aset, branding, kredensial, atau kode proprietary yang disalin.
- **Honest status & evidence:** UI dilarang menampilkan status "berhasil" tanpa konfirmasi nyata dari operasi/provider terkait. Nilai kuota/token yang tidak tersedia wajib ditandai `Unknown` / `Unavailable`, bukan direkayasa.
- **Official API first:** Utamakan API resmi/OAuth dengan konfigurasi terpisah dari business logic. Integrasi berbasis sesi browser (WebView) tidak masuk jalur inti MVP dan jika dipertimbangkan kelak harus terisolasi penuh dan ditinjau terhadap Terms of Service provider.
- **Local-first & privacy by default:** Seluruh percakapan, konfigurasi agent, task chain, dan log audit tersimpan lokal. Cloud sync bersifat opsional (*opt-in*) di fase mendatang.
- **Least privilege & explicit consent:** Tidak ada auto-approve aktif secara default. Tidak ada akses tool eksternal/MCP tanpa izin eksplisit berlingkup (*scoped grant*).

---

## 2. Target Pengguna & Skenario Utama

| Persona | Kebutuhan Utama | Konteks Perangkat |
|---|---|---|
| **Solo Builder / Power User** | Berpindah dan membandingkan jawaban dari beberapa provider resmi & gateway (Anthropic, OpenAI, Gemini, OpenRouter, Vikey, LiteLLM, Ollama/Custom) dengan satu vault API key terenkripsi. | Satu HP Android RAM 6 GB sebagai perangkat utama, tanpa ketergantungan pada desktop/ADB. |
| **Workflow Orchestrator** | Menjalankan *Broadcast* (satu prompt ke banyak model/agent) dan *Task Chain* (output langkah N diteruskan terkontrol ke langkah N+1) dengan status transparan, pause/cancel, dan pemulihan saat proses mati. | Jaringan mobile tidak stabil, layar sering berpindah/backgrounding, RAM terbatas. |
| **Privacy-Conscious Engineer** | Memastikan kredensial tidak bocor ke log, export, atau antar-provider; bisa meninjau keputusan izin (*Decision Inbox*) dan audit log lokal. | Ingin kontrol penuh atas API key miliknya (BYOK — Bring Your Own Key). |

---

## 3. Scope Provider & Strategi Adapter

Sesuai Master Directive §3, cakupan provider dibagi menjadi tiga kelompok. Seluruh provider diakses melalui **Provider Adapter** dan **Capability Registry** terstandar (detail di [PROVIDER_ADAPTER_CONTRACT.md](../architecture/PROVIDER_ADAPTER_CONTRACT.md)):

| Kategori | Provider | Status Verifikasi Saat Ini | Target Fase |
|---|---|---|---|
| **Official API** | OpenAI GPT | **U** — Perlu verifikasi endpoint/model/pricing/ToS resmi sebelum coding | MVP (kandidat adapter #1) |
| **Official API** | Google Gemini | **U** — Perlu verifikasi endpoint/auth/quota/ToS resmi sebelum coding | MVP (kandidat adapter #2) |
| **Official API** | Anthropic Claude | **U** — Perlu verifikasi endpoint/version header/streaming sebelum coding | MVP / P1 (kandidat adapter #3) |
| **API Gateway** | OpenRouter | **U** — Umumnya OpenAI-compatible; perlu verifikasi header & metadata biaya | P1 (awal) |
| **API Gateway** | LiteLLM (self-hosted/proxy) | **U** — Bergantung konfigurasi pengguna; OpenAI-compatible proxy | P1 |
| **API Gateway** | Vikey | **U** — Dokumentasi resmi endpoint/auth/capability **wajib** diverifikasi sebelum implementasi | P1 (gated oleh verifikasi API) |
| **Local / Custom** | Ollama | **U** — REST API lokal/LAN; perlu validasi HTTP cleavage & keamanan jaringan | P1 |
| **Local / Custom** | Custom Provider (OpenAI-compatible) | **C** — Preset generik dengan base URL, header auth, & capability opt-in | P1 |

> **Aturan MVP (`project/DECISIONS.md`):** MVP wajib memiliki dukungan multi-provider dengan **minimal dua adapter terkualifikasi** yang lulus *conformance test suite* menggunakan API resmi/terdokumentasi.

---

## 4. Functional Requirements (FR)

### FR-01: Provider & Model Registry
- Pengguna dapat menambah, mengedit, menguji koneksi (*connection test*), menonaktifkan, dan menghapus konfigurasi provider.
- Setiap provider menampilkan **Capability Badge** yang nyata: `streaming`, `systemPrompt`, `toolCalling`, `vision`, `usageMetadata`, `modelListing`, `reasoningTokens`.
- Sistem membedakan status adapter: `Verified`, `Custom/Unverified`, `Degraded`, `Unavailable`.

### FR-02: API Key Vault & Credential Isolation
- Pengguna dapat menyimpan, memberi label, mengganti, dan menghapus API key menggunakan enkripsi berbasis **Android Keystore**.
- Key tidak pernah ditampilkan utuh setelah disimpan (hanya *masked fingerprint*, mis. `••••a1b2`).
- Satu key hanya terikat ke provider yang dikonfigurasi (tidak ada pengiriman key lintas host secara tidak sengaja).
- Key otomatis dikecualikan dari backup Android standar, log aplikasi, crash report, dan ekspor pengaturan biasa.

### FR-03: Multi-Provider Chat & Agent Profiles
- Pengguna dapat membuat profil *Agent* (nama, provider + model, system prompt, temperature/maxTokens dalam batas capability provider, deskripsi peran).
- Mendukung percakapan streaming dengan tombol **Stop/Cancel**, retry eksplisit pada error transien, indikator latensi, dan tampilan token usage (**hanya** jika dikirim oleh provider; selain itu tampil `N/A`).
- Riwayat percakapan tersimpan lokal dan dapat dicari, diekspor (tanpa secret), dan dihapus.

### FR-04: Broadcast (Fan-Out Terkontrol)
- Pengguna dapat mengirim satu prompt ke beberapa profil Agent yang dipilih (mis. 2–5 agent, dibatasi *resource scheduler*).
- Eksekusi default bersifat **terbatas konkurensinya** (default `1`–`2` request paralel untuk menjaga stabilitas jaringan & RAM 6 GB) dengan status **per-agent** yang independen (`Queued`, `Running`, `Streaming`, `Succeeded`, `Failed`, `Canceled`).
- Kegagalan satu agent tidak membatalkan atau menyamarkan hasil agent lain. Tidak boleh ada duplikasi kirim saat resume/retry.

### FR-05: Task Chain (Pipeline Berurutan & Durable)
- Pengguna dapat mendefinisikan urutan langkah (`Step 1 → Step 2 → Step N`) dengan template handoff (`{{prev_output}}`).
- Sebelum mengirim output langkah sebelumnya, aplikasi memeriksa estimasi batas konteks/ukuran karakter dan **memperingatkan secara eksplisit** bila terjadi truncation (tidak memotong diam-diam).
- State setiap langkah dipersist ke database lokal agar tahan terhadap *process death*; jika langkah ke-K gagal, chain berhenti di `Failed`/`Paused` dan langkah berikutnya **tidak** berjalan dengan input palsu.
- Mendukung *resume from failed step* dan *inspect handoff payload*.

### FR-06: Decision Inbox & Approval Policy
- Seluruh aksi sensitif (mis. menjalankan Broadcast/Chain berbiaya ke >N agent, penggunaan tool di P1+, impor skill eksternal) masuk ke **Decision Inbox** dengan pilihan `Allow Once`, `Reject`, dan (opsional) aturan terbatas.
- **Auto Approve** bersifat **OFF secara default** dan tidak disarankan pada MVP (MVP cukup konfirmasi manual eksplisit; aturan otomatis terbatas baru dipertimbangkan di P1 dengan audit trail wajib).

### FR-07: Local Usage Analytics & Provenance
- Mencatat statistik lokal berbasis event nyata: jumlah request, status sukses/gagal, latensi, serta input/output token **jika tersedia dari respons provider**.
- Tidak ada angka biaya/kuota yang diklaim "eksak" jika tidak diberikan oleh API provider.

### FR-08: Prompt Presets & Export/Import Pengaturan Aman
- Pengguna dapat menyimpan, mengedit, dan mengelompokkan prompt preset lokal.
- Fitur ekspor/impor pengaturan menggunakan format JSON berversi dan **wajib** mengecualikan API key, token, dan sesi privat, serta memvalidasi skema sebelum commit ke DB.

### FR-09: Skill Catalogue Lokal (Read-Only / P1)
- Di P1, pengguna dapat mengimpor file skill berbasis teks (`SKILL.md` / format tervalidasi) yang diperlakukan sebagai **untrusted data** (tanpa eksekusi kode, dengan metadata asal/hash dan peringatan risiko prompt injection).
- Tidak ada bundel 213 skill pihak ketiga tanpa verifikasi lisensi dan provenance.

---

## 5. Non-Functional Requirements (NFR) — Target Perangkat RAM 6 GB

| Kategori | Requirement | Target Awal (Belum Terukur — Akan Divalidasi di Device) |
|---|---|---|
| **Memori (RAM)** | Tidak ada kebocoran memori dari stream/observer; tanpa WebView persisten di MVP; konkurensi request terbatasi. | Idle RSS target `< 150 MB`; aktif streaming 2 agent `< 250 MB` |
| **Startup Time** | Inisialisasi DB & Keystore malas (*lazy*); tidak ada request jaringan blocking di main thread. | Cold start ke layar utama `< 2.0 detik` pada perangkat RAM 6 GB |
| **Ukuran APK** | R8/ProGuard & resource shrinking pada release build; tanpa native `.so` berat (tanpa WireGuard/Chromium embed di MVP). | APK release target `< 20 MB` (tanpa asset media besar) |
| **Reliabilitas** | State Task Chain & Broadcast tahan *process death* via SQLite/Room + WorkManager untuk tugas terjadwal ringan. | 0 duplikasi request otomatis pada *force-stop* / rotasi layar |
| **Keamanan** | Zero secrets in git/log/export; HTTPS wajib untuk endpoint publik (HTTP cleartext diblokir kecuali opt-in eksplisit untuk host lokal/LAN seperti Ollama). | 0 temuan secret pada pemindaian statis & unit test redaction |
| **Offline / Jaringan Buruk** | Seluruh riwayat, preset, dan konfigurasi tetap dapat dibaca offline; error timeout/DNS/401/429 ditampilkan dengan aksi pemulihan jelas. | Timeout terkonfigurasi per provider; retry hanya untuk error transien & idempoten |
| **Baterai & Background** | Tidak ada foreground service permanen / polling agresif saat aplikasi di latar belakang. | 0 background wake-lock yang tidak dibutuhkan user |
| **Aksesibilitas** | Label `contentDescription`, kontras WCAG AA, dukungan font scaling sistem, touch target minimal `48dp`. | Lolos audit Compose accessibility dasar |

---

## 6. Non-Goals (Tidak Dibangun pada MVP)

1. Kloning UI, aset, atau katalog skill proprietary dari MuseHub atau kompetitor lain.
2. Otomasi login browser / impor cookie sesi web / bypass CAPTCHA atau pembatasan provider.
3. VPN / WireGuard tunnel bawaan atau per-app proxy kompleks.
4. Panggilan suara real-time (*voice call room*) yang tidak memiliki jalur audio provider nyata.
5. Eksekusi kode lokal / shell bridge / kontrol komputer jarak jauh.
6. Cloud sync wajib, akun user server MUSE NEXUS, atau sistem lisensi/monetisasi berbayar.
7. Pairing antar-perangkat / grup multi-perangkat (LAN/relay).
8. WebView *warm slots* atau 15–50 agent aktif paralel.

---

## 7. Matriks Keberhasilan MVP (Exit Criteria Stage 2 → MVP Release)

MVP dinyatakan siap diuji pengguna apabila:
- Minimal **2 provider resmi** lulus conformance test (mock HTTP + uji langsung dengan disposable test key).
- Seluruh unit test domain, state machine, adapter parser, redaction logger, dan DB migration lulus.
- Build debug & release (R8) berhasil tanpa error kritis.
- Skenario manual pada **HP Android RAM 6 GB** terverifikasi: tambah key, chat streaming + cancel, Broadcast 2–3 agent (termasuk 1 error), Task Chain 3 langkah (termasuk truncation warning & force-stop recovery), export/import tanpa kebocoran secret.
- Tidak ada secret di repository, APK, log, maupun file export.

---

## 8. Keputusan Terbuka yang Memerlukan Persetujuan Pengguna

Mengacu pada [DECISIONS.md](../../project/DECISIONS.md) dan temuan Stage 1:
1. **Min SDK Android:** Direkomendasikan `minSdk = 26` (Android 8.0) agar mendukung `java.time` dan keamanan Keystore modern dengan baik, `targetSdk = 35` / `compileSdk = 36` (sesuai SDK yang tersedia di environment Remote Agent).
2. **Dua Provider MVP Pertama:** Rekomendasi awal adalah **Google Gemini** dan **OpenAI GPT** (atau **Anthropic Claude** sebagai salah satu dari dua), tergantung provider mana yang pengguna miliki akses API test key-nya.
3. **Bahasa UI Default:** Bahasa Indonesia (dengan string resources terpisah `values/` dan `values-in/` agar siap dwibahasa EN/ID).
4. **Prioritas Stage 1 yang Masih Terbuka:** Apakah audit dinamis MuseHub APK (PRO/BETA matrix) tetap dijalankan paralel secara terpisah, atau pengembangan *clean-room* MVP boleh dimulai setelah dokumen Stage 2 ini disetujui?
