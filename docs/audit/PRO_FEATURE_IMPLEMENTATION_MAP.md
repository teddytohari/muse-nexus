# S1-E2 — Pro Feature Implementation Map (`id.gegevision.musehub` v3.7.0)

**Evidence class:** **A — Artifact inspected** (JADX `1.5.7` decompilation + `dexdump` cross-check).  
**Runtime status:** **All dynamic tests remain `NOT RUN`.** Code inspection proves implementation logic exists, not that every edge case passes on device.

---

## 1. Account Slots 1–15
- **Classes & methods:** `Slot` (`MAKS = 15`, `kelasUntuk(int)`), `Slot1Account`–`Slot15Account` (each overrides `slot()` returning `1..15`), `AccountActivity` (base UI/lifecycle), `AccountRuntime` (WebView/bridge singleton per process), `HubApplication` (`onCreate()`, `suffixUntukProsesIni()`, `namaFolderDataSlot(int)`), `Lisensi` (`MAKS_FREE = 5`, `MAKS_PRO = 15`, `bolehTambah(int, boolean)`, `aktif(...)`, `jumlahAktif(...)`).
- **Call flow:** `MainActivity` launches `Slot.kelasUntuk(slot)` → Android spawns dedicated process `:akun_slotN` → `HubApplication.onCreate()` sets `WebView.setDataDirectorySuffix("akun-slotN")`.
- **I/O:** Input `slot` (`1..15`); outputs isolated `app_webview_akun-slotN` directory and per-slot status/avatar files.
- **Storage:** Roster metadata in `Roster` (`filesDir`), WebView profile in `app_webview_akun-slotN`.
- **Error handling:** `Slot.kelasUntuk()` returns `null` outside `1..15`; `HubApplication.onCreate()` silently catches `Throwable` around `setDataDirectorySuffix`.
- **Success/fail conditions:** Free allows first 5 slots (`Lisensi.bolehTambah`: `count < (isPro ? 15 : 5)`); Pro unlocks up to 15. **Static resolution clue for Free 3 vs 5:** code strictly enforces **`5`**, confirming `"3 slots"` is stale copy (`PRO-001` still required to confirm dynamically).
- **Server deps:** None for slot launching itself; entitlement flag comes from `Preferensi.proAktif()`.
- **Limitations:** Fixed compile-time cap of 15 slot activities/processes; running many awake processes multiplies RAM usage.

## 2. Pro License & Entitlement
- **Classes & methods:** `Lisensi` (`verifikasi(String)`, `verifikasiDengan(String, String)`, `dicabut(...)`, `denganStatusDicabut(...)`, `denganStatusDevice(...)`, `perluSegarkanDicabut(...)`, `payloadAktivasi/Cek/Klaim`, `uraiHasilOnline/Klaim`, `KUNCI_PUBLIK`, `DICABUT_TTL_MS = 21600000`), `Preferensi` (`muat/simpan`, `aturKunciLisensi`, `lisensi()`, `proAktif()`, `segarkanDicabut()`, `kirimOnline()`, `aktivasiOnline()`, `klaimOnline()`), `FiturProActivity`, `PengaturanActivity`.
- **Call flow:** `Preferensi.lisensi()` chains: `Lisensi.verifikasi(kunciLisensi)` (`SHA256withECDSA` against pinned EC P-256 X.509 `KUNCI_PUBLIK`, checks `v == 1`, `paket == "pro"`, non-empty `nama`) → `denganStatusDicabut(lisensiDicabutIds)` → `denganStatusDevice(lisensiDilepas)`. Background thread `Preferensi.segarkanDicabut()` (TTL **6 hours**) fetches `GET /v1/licenses/revoked`, then (if key valid & not revoked) posts `POST /v1/licenses/cek` with `installHash` (`LaporBug.installHash()`) & app version `"3.7.0"` (bytecode-verified).
- **I/O:** Key format `MHUB1.<base64url-json>.<base64url-ecdsa-sig>` (max 2,048 chars; payload max 1,024 B; sig max 256 B); server JSON `{ ok, deviceCount, maksDevice (default 3) }` or `{ code, message }`.
- **Storage:** **Plaintext** `filesDir/preferensi.json` (non-atomic `FileOutputStream` write) storing `kunciLisensi`, `lisensiDicabutIds`, `lisensiDicekPada`, `lisensiDeviceTerdaftar`, `lisensiPerluAktivasi`, `lisensiDilepas`, `lisensiPesanDevice`.
- **Error handling:** Network errors return `HasilOnline.jaringan()` / `HasilKlaim.jaringan()` and leave prior cached booleans untouched; invalid/revoked/detached codes clear `lisensiDeviceTerdaftar` and update `lisensiDilepas` / `lisensiDicabutIds`.
- **Success/fail conditions (Question B):**
  - **Online:** Server validates key/email/device count (default max 3 devices) and returns revoked list.
  - **Offline:** **No offline expiry timer exists in `Preferensi.lisensi()`.** A cryptographically valid `MHUB1` key stays `sah = true` offline indefinitely unless previously flagged in `lisensiDicabutIds` or `lisensiDilepas`.
  - **Revocation:** Server revocation list is cached up to 6 hours (`DICABUT_TTL_MS = 21600000`), and `/v1/licenses/cek` can also set `dicabut` or `device_dilepas` immediately when reached.
- **Server deps:** Cloudflare Workers `https://musehub-feedback.gegemail.workers.dev/v1/licenses/{activate,cek,claim,revoked}`.
- **Limitations:** Hand-rolled JSON parser in `Lisensi.java` (`posisiNilai`/`ambilTeks`/`ambilAngka`) instead of `JSONObject`; plaintext non-atomic `preferensi.json`; entitlement check is client-side boolean (`proAktif()`).

## 3. API Key Vault
- **Classes & methods:** `BankApiKey` (`bolehTambah`, `samar`, `validasi`, `kunciKeystore`, `muat`, `tulis`, `tambah`, `hapus`, `normalLabel`), `BankApiKeyActivity` (`barisEntri`, `salinKunci`).
- **Call flow:** `BankApiKeyActivity` passes `Preferensi.proAktif()` to `BankApiKey.tambah(ctx, isPro, label, key)` → validates (`label` 1–60 chars, `key` 1–4,096 chars, case-insensitive unique label) → loads/decrypts existing list → appends entry → re-encrypts & atomically saves.
- **Storage:** `filesDir/bank-api-key.json` encrypted with `AndroidKeyStore` AES-256-GCM (alias `musehub-bank-api-key`, random IV per write, 128-bit GCM tag, atomic `.tmp` + `renameTo()`).
- **Error handling:** Decryption/read failure returns `null` from `muat()`, causing `tambah()` to fail closed with `GALAT_SIMPAN` (avoids wiping unreadable keys).
- **Clipboard:** `BankApiKeyActivity.salinKunci()` copies plaintext key to `ClipboardManager` and sets `android.content.extra.IS_SENSITIVE = true` on API 33+ (Android 13+).
- **Server deps:** None.
- **Limitations:** No `setUserAuthenticationRequired` / biometric lock on Keystore key; Keystore alias is never deleted when last entry is removed; `Math.random()` used for entry ID suffix; Pro gate checked solely via caller boolean; see [KEY_VAULT_IMPLEMENTATION_AUDIT.md](../security/KEY_VAULT_IMPLEMENTATION_AUDIT.md).

## 4. Broadcast
- **Classes & methods:** `BroadcastJob` (`MAX_TEXT = 2000`, `baru`, `idBaru`, `tandaiMengirim`, `tulisHasil`, `tandaiTerputus`, `batal`, `selesai`, `ringkasan`, `simpan`, `baca`, `belumSelesai`), `BroadcastActivity` (`TIMEOUT_SLOT_MS = 120000`, `batalkan`), `KerjaTim` (`ringkasanApprovalBroadcast`).
- **Call flow:** User selects target slots & text (or resumes job queued by Scheduled Send) → approval dialog (unless Auto Approve enabled) → sequential slot launch via `Intent` (`Slot*Account`) → polls slot status until terminal or `TIMEOUT_SLOT_MS` (120 s) → persists per-slot result (`ok`, `gagal`, `dibatalkan`).
- **Storage:** `filesDir/broadcast/<jobId>.json` (plaintext JSON, atomic `.tmp` + `renameTo` with copy fallback).
- **Retry / Timeout / Cancel / Duplicate prevention (Question D):**
  - **Timeout:** **YES** — `TIMEOUT_SLOT_MS = 120000` (2 min) marks slot `gagal` (`KirimOtomatis.ALASAN_NOT_SENT`); `tandaiTerputus(long)` recovers stale `mengirim` entries older than `StatusAkun.SEGAR_MS` as `gagal` / `"terputus"`.
  - **Cancel:** **YES** — `BroadcastJob.batal()` sets `cancelled = true`, marks non-terminal slots `dibatalkan`, cancels progress notification (`Notifikasi.batalkanProgres`).
  - **Duplicate prevention:** **PARTIAL** — `baru()`/`dariJson()` deduplicate `targets` list, and `tulisHasil()` refuses overwriting terminal statuses (`ok`/`gagal`/`dibatalkan`). However, if process dies mid-send before terminal result is written, a resumed job may mark `mengirim` as `terputus` and leave actual remote delivery uncertain (`unknown` vs delivered).
  - **Automatic retry:** **NO** automatic retry loop observed on `gagal` slots (manual resume/re-run only).
- **Server deps:** Relies on Muse web UI inside target slot WebView.
- **Limitations:** **Silent truncation at 2,000 chars** in `BroadcastJob.baru()` (`substring(0, 2000)` with no flag in model). Plaintext JSON storage.

## 5. Task Chain
- **Classes & methods:** `RantaiTugas` (`baru`, `kini`, `terminal`, `jumlahSelesai`, `simpan`, `baca`, `hapus`; inner `Langkah`), `RantaiActivity` (`majukan`, polling every `2000 ms` or `4000 ms` in `Preferensi.ringan` mode), `KerjaTim` (handoff formatting, line 116 truncation at `1500` chars appending `"\n…(dipotong)"`).
- **Call flow:** `RantaiTugas.baru(steps)` assigns deterministic `pesanId = rantaiId + "-langkah-" + i` → sequentially dispatches step `indeks` to `RuangObrolan` bell/queue → polls `majukan()` → forwards reply (truncated at 1,500 chars with marker) to next step.
- **Storage:** Single active chain file `filesDir/rantai/rantai.json` (atomic `.tmp` + `renameTo`, plaintext JSON).
- **Retry / Timeout / Cancel / Duplicate prevention (Question D):**
  - **Cancel:** **YES** — marks step `dibatalkan` and consumes pending bell via `RuangObrolan.konsumsiBel(...)`.
  - **Duplicate prevention:** **PARTIAL** — deterministic `pesanId` and `belId` tracking.
  - **Timeout / automatic retry:** Handled indirectly via bell/account reply status rather than a dedicated per-step `TIMEOUT` constant in `RantaiTugas.java` itself (dynamic verification needed in `PRO-009`, `PRO-025`).
- **Server deps:** Indirect via Muse web UI per step slot.
- **Limitations:** Single `rantai.json` file (no multi-chain history); hard 1,500-char handoff truncation (marked `…(dipotong)` in `KerjaTim.java`); plaintext prompt/output storage.

## 6. Team Skills
- **Classes & methods:** `SkillActivity` (loads `assets/katalog-skill.json`, `assets/paket-skill/<cat>.md`, `assets/skill-isi/<folder>.md`, exports `.md` via `ContentResolver.openOutputStream`).
- **Storage:** Read-only APK assets; exported category packs written to user-selected/MediaStore URI (`paket-skill-<cat>.md`).
- **Server deps:** None for catalogue browsing/export.
- **Limitations:** `assets/skill-isi/remotion.md` exists outside `katalog-skill.json` (214 vs 213); 72/214 contain URLs and 42/214 contain shell/script keywords (static scan in S1-E1).

## 7. Skill Transfer
- **Classes & methods:** `TransferSkill` (`MAKS_RIWAYAT = 100`, `bolehTransfer`, `validasi`, `adaDiKatalog`, `duplikatMenunggu`, `teksTransfer`, `statusDariBel`, `pangkas`, `muat`, `simpan`), `TransferSkillActivity`.
- **Call flow:** Validates Pro flag, `dariSlot != keSlot`, skill exists in catalog → checks `duplikatMenunggu()` → composes chat message via `teksTransfer()` → queues via `RuangObrolan` bell (`belId`, `pesanId`).
- **Storage:** `filesDir/transfer-skill.json` (atomic `.tmp` + `renameTo`, capped at 100 entries).
- **Retry / Error handling:** `statusDariBel()` transitions `"menunggu"` → `"terkirim"` on success, or `"gagal"` when non-retryable or attempt count **`i >= 3`**.
- **Server deps:** Indirect via Muse web UI.
- **Limitations:** **Does NOT transfer `.md` files.** `teksTransfer()` explicitly tells the receiving account *"No skill files are attached."* Reply is not verified installation proof.

## 8. Auto Approve
- **Classes & methods:** `AutoApprove` (`BERKAS = "auto-approve.json"`, `JENIS_BROADCAST = "broadcast"`, `JENIS_RANTAI = "rantai"`, `baca`, `tulis`, `atur`, `putuskan`, `bolehAtur`, `boleh`).
- **Storage:** `filesDir/auto-approve.json` (atomic `.tmp` + `renameTo`).
- **Safety posture:** **Both rules default to `false`**. Fails closed to `false` on missing file, parse exception, unknown rule type, or `!isPro` (`putuskan()`). Enabling requires `isPro == true` (`bolehAtur()`). Disabling is allowed even when Free.
- **Server deps:** None.
- **Limitations:** Plaintext JSON (no signature/integrity HMAC); only covers `broadcast` and `rantai` confirmation dialogs (does NOT bypass Muse-side permissions).

## 9. Scheduled Send
- **Classes & methods:** `JadwalKirim` (`MIN_JEDA_MS = 60000`, `validasi`, `muat`, `simpan`, `pasangAlarm`, `batalkanAlarm`, `pasangUlangSemua`, `pendingIntent`), `JadwalKirimReceiver` (`onReceive`, `jatuhTempo`), `JadwalKirimActivity`.
- **Call flow:** Validates text (1–2,000 chars), slot (`1..15`), time (`>= now + 60s`) → schedules `AlarmManager.setExactAndAllowWhileIdle` (or inexact `setAndAllowWhileIdle` if `canScheduleExactAlarms() == false` on API 31+) with `PendingIntent` flags `0x0C000000` (`FLAG_UPDATE_CURRENT | FLAG_IMMUTABLE`). On `BOOT_COMPLETED`, reschedules future entries and calls `jatuhTempo()` on overdue ones.
- **Storage:** `filesDir/jadwal-kirim.json` (**non-atomic** `FileOutputStream` write).
- **Critical behavior:** `JadwalKirimReceiver.jatuhTempo()` **never sends messages automatically**. It creates a `BroadcastJob` in `filesDir/broadcast/`, sets status `"antre-broadcast"`, and posts a notification instructing the user to open Broadcast and resume sending.
- **Server deps:** None.
- **Limitations:** Non-atomic save; manual user step required when due; missing-account deletion marks entry `"gagal"` truthfully.

## 10. Analytics
- **Classes & methods:** `StatistikTim` (`hitung(Context, boolean)`, `jumlahBatang`, `ringkasBroadcast`, `semuaBroadcast`), `Aktivitas`, `AnalitikActivity` (`panelRingkasan`, `panelAktivitas`, `panelKerjaTim`, `panelToken`).
- **Storage:** Reads local files (`Roster`, `Hangat`, `Aktivitas`, `RuangObrolan`, `BroadcastJob`).
- **Server deps:** None.
- **Limitations:** Strictly local-device counts (no cross-device sync); `capHangat = 3` hardcoded in `StatistikTim.Ringkasan`.

## 11. Token Monitoring
- **Classes & methods:** `Kuota` (`AMBANG_WARN = 80`, `HASH_BAWAAN`, `SKRIP_PENGAMAT`, `Model.dariPayloadBridge`, `nilaiSisaAdditional`, `totalAdditional`), `AccountRuntime.JembatanKuota.onKuota()`, `KerjaTim.bolehRingkasanToken(boolean)` / `ringkasanToken()`, `AnalitikActivity.panelToken(boolean)`.
- **Call flow:** When `AccountRuntime.hostMuse(url)` is true on `onPageFinished()`, injects `Kuota.SKRIP_PENGAMAT` → attempts Next.js Server Action `POST /` with `Next-Action` header (resolving hash from `/_next/static/` JS chunks or `HASH_BAWAAN`), falling back to DOM `MutationObserver` scraping → sends JSON via `window.HubBridge.onKuota(json)` → triggers `Notifikasi.tokenMauHabis` at >= 80% → writes status snapshot & up to 24 KB raw capture to `Diagnostik`. All-account summary in `AnalitikActivity.panelToken()` is gated by `KerjaTim.bolehRingkasanToken(isPro)`.
- **Server deps:** Scrapes `muse.ai` internal Next.js Server Action / DOM (fragile to upstream web changes; **no official API**).
- **Truthfulness:** `TotalAdditional` and `ringkasanToken` honestly distinguish `terbaca`, `persenSaja`, and `belumTerbaca` (displays `—` / `"Not read yet"` instead of fake zeros).
- **Limitations:** Fragile scraping; raw 24 KB `tangkapan` payload forwarded through unorigin-scoped `HubBridge` (see [WEBVIEW_BRIDGE_SECURITY_AUDIT.md](../security/WEBVIEW_BRIDGE_SECURITY_AUDIT.md)).
