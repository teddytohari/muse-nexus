# MUSE NEXUS — S1-E3 Mobile Evidence Register

**Last updated:** 2026-12-25 (UTC)  
**Target build:** `MuseHub-Android-v3.7.0.apk` (SHA-256 `1b9532c8...51694f` verified in `S1-E1`)  
**Runtime evidence collected so far:** **`1` `PASS` (`EV-002` / `BASE-002`, visible permissions only), `8` `PARTIAL` (`EV-001` / `BASE-001`, `EV-003` / `BASE-003`, `EV-027` / `PRO-017`, `EV-004` / `SUP-003`, `EV-043` / `BETA-006`, `EV-032` / `PRO-020`, `EV-034` / `PRO-022`, `EV-035` / `PRO-023`)**, `0` `FAIL`, `0` `BLOCKED`, `41` `NOT RUN`. *(No test marked `Runtime verified` for all internal functions.)*

---

## 1. Evidence Taxonomy (Strict Separation)

| Label | Definition | Can prove `Runtime verified`? |
|---|---|---|
| **`Static code evidence`** | Proven from `S1-E1`/`S1-E2` APK manifest, DEX, JADX `1.5.7`, or `dexdump` bytecode | **NO** — never counts as runtime proof |
| **`User observed`** | Tester manually ran the test on phone and described exact observed behavior | Partial (supports finding; stronger with screenshot) |
| **`Screenshot verified`** | Redacted screenshot or screen recording directly confirms UI state/message | Yes (visual proof of UI behavior) |
| **`Log verified`** | Sanitized error text, app diagnostics snippet, or Android crash dialog text *(no ADB/logcat required)* | Yes (for error/crash claims) |
| **`Runtime verified`** | Executed on running MuseHub v3.7.0 with `User observed` **+** matching `Screenshot verified` or `Log verified` | **YES** |

> **Privacy rule:** Do **not** commit unredacted screenshots containing emails, API keys, license keys, pairing tokens, session cookies, or public IP addresses to GitHub (especially while `teddytohari/muse-nexus` is `PUBLIC`). Record sanitized summaries and safe filenames/hashes here.

---

## 2. Runtime Evidence Register (Pre-Seeded — Awaiting User Execution)

| EvID | Test ID | Suite | Date (WIB) | Device / Android / WebView | Tier | Status | Evidence Level | Static Context (NOT runtime proof) | User Actual Result Summary | Redacted Artifact Ref |
|---|---|---|---|---|---|---|---|---|---|---|
| EV-001 | BASE-001 | A | 2026-12-25 | Xiaomi C65 / Android 15 / WebView `156.08154.107` *(User observed)* | *TBD* | **`PARTIAL`** | `Screenshot verified` (storage) + `User observed` (device/SW); **NOT** `Runtime verified` | Manifest `v3.7.0` (`versionCode=71`, minSdk 28, targetSdk 34) | RAM `6 GB`, MuseHub `3.7.0` (`User observed`). Storage (`Screenshot verified`): App size `11.25 MB`, User data `29.36 MB`, Cache `11.98 MB`, Total `40.61 MB` *(note: `11.25 + 29.36 = 40.61 MB`, cache included/nested in user data per Android UI)*. Missing battery-mode & device/version screenshots. | User-provided Android storage screenshot (not committed to Git) + user-provided device/software note |
| EV-002 | BASE-002 | A | 2026-12-25 | Xiaomi C65 / Android 15 / MuseHub `3.7.0` | *TBD* | **`PASS`** *(visible permissions only)* | **`Screenshot verified`** | 7 manifest permissions declared incl. `SCHEDULE_EXACT_ALARM`, `REQUEST_INSTALL_PACKAGES` | Notifications: `Granted / Diizinkan`; Microphone: `Denied / Tidak diizinkan`; Manage app if unused: `Enabled / Aktif`. **Scope limit:** only permissions visible on App permissions screen verified; other manifest/special permissions (`SCHEDULE_EXACT_ALARM`, `REQUEST_INSTALL_PACKAGES`, etc.) not shown here. | User-provided screenshot: Android Settings → Apps → Muse Hub → App permissions (not committed to Git) |
| EV-003 | BASE-003 | A | 2026-12-25 | Xiaomi C65 / Android 15 / RAM `6 GB` / MuseHub `3.7.0` | *TBD* | **`PARTIAL`** | `Screenshot verified` (online & offline dashboards) + `User observed` (closed from Recents, reopened offline, clickable menus/features); **NOT** `Runtime verified` for all internal functions | — | **Online** (`Screenshot verified`): app opened, dashboard normal, account list & slot info visible. **Offline** (`Screenshot verified` + `User observed`): closed fully from Recent Apps, Airplane mode enabled, reopened offline; dashboard remained normal, account list & slot info visible, menus/features clickable. **Scope limit:** network-dependent internal functions not verified offline; ID/EN switch, theme, and Paket Pro check not reported separately. | User-provided online & offline dashboard screenshots (not committed to Git) + user observation note |
| EV-004 | SUP-003 | A | 2026-12-25 | Xiaomi C65 / Android 15 / RAM `6 GB` / MuseHub `3.7.0` | *TBD* | **`PARTIAL`** | **`Screenshot verified`** (page & empty state) | Starter kit notes Decisions non-Pro | Menu `Keputusan` found in navigation and opened. Title: `Keputusan`. Description: `"Izin yang menunggu keputusanmu, dari akun mana pun."` Waiting count: `0`. Empty state: `"Tidak ada yang menunggu."` Button: `Ke Ruang Obrolan`. Short history shows no decisions recorded yet. Copy explains permission cards appear here & in Ruang Obrolan, and no message is sent before user decides. **Scope limit:** approve/reject workflow **not** tested because no pending request existed. | User-provided screenshot: `Keputusan` page (not committed to Git) |
| EV-005 | PRO-001 | B | — | — | — | **NOT RUN** | `Static code evidence` only | `Lisensi.MAKS_FREE=5`, `MAKS_PRO=15` vs stale `"3 slots"` string | *Pending — critical Free 3 vs 5 check* | — |
| EV-006 | SUP-001 | B | — | — | — | **NOT RUN** | `Static code evidence` only | 15 `:akun_slotN` processes + `setDataDirectorySuffix` | *Pending — S0 isolation check* | — |
| EV-007 | SLOT-001 | B | — | — | — | **NOT RUN** | — | — | *Pending* | — |
| EV-008 | PRO-013 | C | — | — | — | **NOT RUN** | `Static code evidence` only | `BankApiKey` Keystore AES-256-GCM; `samar()` masks last 4 | *Pending* | — |
| EV-009 | VAULT-001 | C | — | — | — | **NOT RUN** | `Static code evidence` only | `BankApiKeyActivity.salinKunci()` sets `IS_SENSITIVE` (API 33+) | *Pending* | — |
| EV-010 | PRO-014 | C | — | — | — | **NOT RUN** | — | — | *Pending* | — |
| EV-011 | PRO-015 | C | — | — | — | **NOT RUN** | `Static code evidence` only | `BankApiKey.hapus()` removes entry (alias retained) | *Pending* | — |
| EV-012 | PRO-016 | C | — | — | — | **NOT RUN** | `Static code evidence` only | `EksporImporKonfig` allowlist excludes secrets; `allowBackup=false` | *Pending* | — |
| EV-013 | PRO-002 | D | — | — | — | **NOT RUN** | `Static code evidence` only | `MHUB1` ECDSA + `/v1/licenses/activate` | *Pending* | — |
| EV-014 | PRO-003 | D | — | — | — | **NOT RUN** | `Static code evidence` only | `DICABUT_TTL_MS=21600000` (6 h) + `/v1/licenses/cek` | *Pending* | — |
| EV-015 | PRO-004 | D | — | — | — | **NOT RUN** | `Static code evidence` only | No offline expiry TTL in `Preferensi.lisensi()` | *Pending* | — |
| EV-016 | PRO-026 | D | — | — | — | **NOT RUN** | `Static code evidence` only | Default `maksDevice=3` (`Multi-Device`) | *Pending* | — |
| EV-017 | PRO-005 | E | — | — | — | **NOT RUN** | `Static code evidence` only | `BroadcastJob` sequential, `TIMEOUT_SLOT_MS=120000` | *Pending* | — |
| EV-018 | PRO-006 | E | — | — | — | **NOT RUN** | — | — | *Pending* | — |
| EV-019 | BC-001 | E | — | — | — | **NOT RUN** | `Static code evidence` only | `BroadcastJob.MAX_TEXT=2000` silent `substring` | *Pending* | — |
| EV-020 | PRO-024 | E | — | — | — | **NOT RUN** | `Static code evidence` only | `tandaiTerputus()` recovers stale `mengirim` | *Pending* | — |
| EV-021 | PRO-007 | F | — | — | — | **NOT RUN** | `Static code evidence` only | `RantaiTugas` deterministic `pesanId`, 2s/4s poll | *Pending* | — |
| EV-022 | PRO-008 | F | — | — | — | **NOT RUN** | `Static code evidence` only | `KerjaTim:116` truncates at 1,500 chars + `…(dipotong)` | *Pending* | — |
| EV-023 | PRO-009 | F | — | — | — | **NOT RUN** | — | — | *Pending* | — |
| EV-024 | PRO-025 | F | — | — | — | **NOT RUN** | `Static code evidence` only | `rantai.json` single atomic file | *Pending* | — |
| EV-025 | SUP-002 | G | — | — | — | **NOT RUN** | `Static code evidence` only | `JadwalKirimReceiver` queues `antre-broadcast` (no auto-send) | *Pending* | — |
| EV-026 | PRO-010 | H | — | — | — | **NOT RUN** | `Static code evidence` only | `TransferSkill.teksTransfer()` prompt-only (no `.md` file) | *Pending* | — |
| EV-027 | PRO-017 | I | 2026-12-25 | Xiaomi C65 / Android 15 / RAM `6 GB` / MuseHub `3.7.0` | *TBD* | **`PARTIAL`** | `Screenshot verified` (visible settings sections) + `User observed` (controls not found) + `Static code evidence` (`false`/`false`) | `AutoApprove` defaults `broadcast=false`, `rantai=false` (`S1-E2`) | Settings screenshot shows `Mode Ringan`, `Notifikasi`, `Sumber Data`, `Data & Sesi`, `Pembaruan`, `Tampilan`. Auto Approve Broadcast & Task Chain controls not found; no settings changed. Default OFF supported statically, **not** yet UI/runtime verified; full Auto Approve behavior **not** tested. | User-provided Settings screenshot (not committed to Git) + user observation note |
| EV-028 | PRO-018 | I | — | — | — | **NOT RUN** | `Static code evidence` only | Strictly 2 rules (`broadcast`, `rantai`) | *Pending* | — |
| EV-029 | PRO-019 | I | — | — | — | **NOT RUN** | — | — | *Pending* | — |
| EV-030 | PRO-011 | J | — | — | — | **NOT RUN** | `Static code evidence` only | 213 catalogue vs 214 `.md` (extra `remotion.md`) | *Pending* | — |
| EV-031 | PRO-012 | J | — | — | — | **NOT RUN** | `Static code evidence` only | 8 `paket-skill/*.md` assets | *Pending* | — |
| EV-032 | PRO-020 | K | 2026-12-25 | Xiaomi C65 / Android 15 / RAM `6 GB` / MuseHub `3.7.0` | *TBD* | **`PARTIAL`** | `Screenshot verified` (tampilan Analytics & Monitor) + `User observed` (belum login; login butuh VPN) + `Runtime verified` (**hanya** membuka halaman & menampilkan data terlihat, **bukan** akurasi seluruh metrik) | `StatistikTim` local-only (`capHangat=3`) (`S1-E2`) | Halaman Analytics & Monitor berhasil dibuka. **Ringkasan:** Akun `5/5` aktif, dipin `0`, pernah dibuka `1`, sesi aktif `0/3`, sesi dibuka hari ini `3`, sesi dibuka 7 hari `3`. **Aktivitas 7 hari:** Sab–Kam `0`, Jum `3` (sesi dibuka per hari, bukan jumlah balasan). **Kerja tim:** Pesan di Ruang `2`, diteruskan antar-akun `0`, Relay menunggu/mengirim/gagal `0/0/0`, Broadcast selesai `0/0`, terkirim/gagal `0/0 dari 0`. **Token (fitur Pro) & Monitor:** **`unavailable / belum terbaca`** (jangan dicatat sebagai `0`); rata-rata & tertinggi belum terbaca, perlu perhatian `0`, akun belum terbaca `5`, sisa token belum terbaca. Pengguna belum login ke akun MuseHub dan login membutuhkan VPN yang belum tersedia untuk pengujian ini. **Scope limit:** data akun, token, akurasi perhitungan, sumber data, persistensi, & pembaruan dinamis **belum** tervalidasi; jangan anggap `5/5` aktif sebagai 5 online atau `0/3` vs `3` sebagai bug; tidak ada kredensial/API key diminta atau disimpan. | User-provided 3 screenshots: Analytics & Monitor (not committed to Git) + user clarification note |
| EV-033 | PRO-021 | K | — | — | — | **NOT RUN** | `Static code evidence` only | `Kuota.TotalAdditional` tracks unread honestly | *Pending* | — |
| EV-034 | PRO-022 | K | 2026-12-25 | Xiaomi C65 / Android 15 / MuseHub `3.7.0` | Free *(per pesan batas)* | **`PARTIAL`** | **`Screenshot verified`** (Preset Prompt & pesan batas 3 preset) | DEX string `"Free: up to 3 ("` | Halaman `Preset Prompt` berhasil dibuka; preset bawaan dan preset pengguna terlihat. Saat batas tercapai, aplikasi menampilkan: `"Batas paket Free tercapai (3 preset). Hapus satu preset atau aktifkan Pro di Pengaturan."` Batas Free yang ditampilkan: **3 preset**. **Scope limit:** persistensi setelah restart dan perlindungan terhadap *silent overwrite* **belum** diverifikasi. | User-provided screenshot: halaman Preset Prompt & pesan batas 3 preset (not committed to Git) |
| EV-035 | PRO-023 | K | 2026-12-25 | Xiaomi C65 / Android 15 / MuseHub `3.7.0` | Free *(per pesan batas)* | **`PARTIAL`** | **`Screenshot verified`** (Stok Konten & pesan batas 5 item) | DEX strings mention Free 5 / Pro unlimited | Menu `Stok Konten` berhasil dibuka; daftar item konten terlihat. Tombol `Tambah stok` tampak tidak aktif setelah batas tercapai. Aplikasi menampilkan: `"Batas Free 5 item tercapai. Pro membuka stok tanpa batas jumlah."` Batas Free yang ditampilkan: **5 item**. **Scope limit:** persistensi setelah restart dan perlindungan terhadap *silent overwrite* **belum** diverifikasi. | User-provided screenshot: halaman Stok Konten & pesan batas 5 item (not committed to Git) |
| EV-036 | PRO-027 | K | — | — | — | **NOT RUN** | `Static code evidence` only | `EksporImporKonfig` allowlist + ignores `KUNCI_SENSITIF` | *Pending* | — |
| EV-037 | BETA-001 | L | — | — | — | **NOT RUN** | `Static code evidence` only | `AiLain` non-streaming REST (15s/60s timeout) | *Pending* | — |
| EV-038 | BETA-002 | M | — | — | — | **NOT RUN** | `Static code evidence` only | `McpHub` custom REST (not MCP JSON-RPC) | *Pending* | — |
| EV-039 | BETA-003 | N | — | — | — | **NOT RUN** | `Static code evidence` only | `Pairing` plaintext `bridge-token.txt`; relay worker | *Pending (`2-HP`)* | — |
| EV-040 | BETA-004 | O | — | — | — | **NOT RUN** | `Static code evidence` only | `MesinVpn` + `libwg-go.so` (untested real peer) | *Pending (`1-HP + Server`)* | — |
| EV-041 | SUP-004 | O | — | — | — | **NOT RUN** | `Static code evidence` only | `ProxyController` WebView vs `DownloadManager` | *Pending* | — |
| EV-042 | BETA-005 | P | — | — | — | **NOT RUN** | `Static code evidence` only | `RuangActivity` local `.m4a` `MediaRecorder` | *Pending* | — |
| EV-043 | BETA-006 | Q | 2026-12-25 | Xiaomi C65 / Android 15 / MuseHub `3.7.0` | *TBD* | **`PARTIAL`** | **`Screenshot verified`** (account picker dialog & local call room) | `PanggilanActivity` local timer placeholder (`S1-E2`) | `Panggilan` button in `Ruang Obrolan` opened account picker displaying `Freelance`, `Agen 2`, `Agen 3`, `Agen 4`, `Agen 5`. Local call room opened for `Freelance` showing `"Uji lokal · tidak tersambung"`, running local timer (`"0:02"`), explicit app message stating MuseHub has no voice-call path to the account and audio is not connected to `Freelance`, and `Akhiri` button. **Scope limit:** no cross-account voice call, no VoIP/WebRTC connection, no audio transfer evidence; no root-cause speculation. | User-provided screenshots: account picker dialog + local call room (not committed to Git) |
| EV-044 | SEC-001 | R | — | — | — | **NOT RUN** | — | — | *Pending* | — |
| EV-045 | SEC-002 | R | — | — | — | **NOT RUN** | `Static code evidence` only | `onPermissionRequest` checks `hostMuse(origin)` | *Pending* | — |
| EV-046 | SEC-003 | R | — | — | — | **NOT RUN** | `Static code evidence` only | `HubBridge` missing origin check (main + popup) | *Pending (`Lab/PC`)* | — |
| EV-047 | PRO-028 | S | — | — | — | **NOT RUN** | `Static code evidence` only | 15 `:akun_slotN` processes | *Pending (Android Settings)* | — |
| EV-048 | PERF-001 | S | — | — | — | **NOT RUN** | — | — | *Pending* | — |
| EV-049 | PERF-002 | S | — | — | — | **NOT RUN** | — | — | *Pending* | — |
| EV-050 | PERF-003 | S | — | — | — | **NOT RUN** | — | — | *Pending* | — |
