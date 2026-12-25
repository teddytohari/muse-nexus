# MUSE NEXUS — S1-E3 Mobile-Only Test Matrix (Suites A–S)

**Last updated:** 2026-12-25 (UTC)  
**Target build:** `MuseHub-Android-v3.7.0.apk` (installed on single Android phone)  
**Execution status:** **`1` `PASS` (`BASE-002`, visible permissions only), `11` `PARTIAL` (`BASE-001`, `BASE-003`, `PRO-001`, `PRO-010`, `PRO-011`, `PRO-017`, `SUP-003`, `BETA-006`, `PRO-020`, `PRO-022`, `PRO-023`), `0` `FAIL`, `0` `BLOCKED`, `38` `NOT RUN`** (zero unverified claims; no other test altered).  
**ID consistency:** Reuses `PRO-001`–`PRO-028`, `SUP-001`–`SUP-004`, and `BETA-001`–`BETA-006` verbatim from existing matrices; adds `BASE-*`, `SLOT-*`, `VAULT-*`, `BC-*`, `SEC-*`, `PERF-*` only for new mobile-only gaps.

## Prerequisite Tags
- **`[1-HP]`** — Can execute right now on a single Android phone (Free tier, no extra server).
- **`[1-HP + Pro]`** — Single phone, requires valid authorized Pro test license.
- **`[1-HP + Key]`** — Single phone, requires disposable low-cap API key.
- **`[1-HP + Server]`** — Single phone, requires user-owned MCP/REST server, proxy, or WireGuard config.
- **`[2-HP]`** — Requires a second Android phone/device.
- **`[Multi-Device]`** — Requires 3–4 devices (for license device-cap testing).
- **`[Lab/PC]`** — Requires controlled test page / local host / extra tooling beyond plain phone usage.

---

## A. Application Baseline
| ID | Req | Sev | Test | Phone Steps (No ADB) | Expected Result | Evidence Needed | Status |
|---|---|---|---|---|---|---|---|
| BASE-001 | `[1-HP]` | S2 | App version & baseline info | Settings → Apps → Muse Hub → check version, storage, battery mode; check About phone (model/Android/RAM) & WebView version | Displays `v3.7.0`; baseline MB & device profile recorded | Screenshot + note | **`PARTIAL`** *(Storage `Screenshot verified`: App `11.25 MB`, User data `29.36 MB`, Cache `11.98 MB`, Total `40.61 MB`. Device/SW `User observed`: Xiaomi C65, Android `15`, RAM `6 GB`, WebView `156.08154.107`, MuseHub `3.7.0`. Missing battery-mode & device/version screenshots → **not** `Runtime verified` yet.)* |
| BASE-002 | `[1-HP]` | S1 | Permissions baseline | Settings → Apps → Muse Hub → Permissions → record every Granted/Denied permission | Only expected permissions requested; `RECORD_AUDIO`/`POST_NOTIFICATIONS`/Exact Alarm remain user-controlled | Screenshot | **`PASS`** *(Scoped to permissions visible on screenshot — `Screenshot verified` on Xiaomi C65, Android 15, MuseHub `3.7.0`: Notifications `Granted / Diizinkan`, Microphone `Denied / Tidak diizinkan`, Manage app if unused `Enabled / Aktif`. Other manifest permissions e.g. `SCHEDULE_EXACT_ALARM`, `REQUEST_INSTALL_PACKAGES` not shown in this screen → **not** claimed verified.)* |
| BASE-003 | `[1-HP]` | S2 | Fresh UI, language & offline start | Toggle Airplane mode → open app → inspect home screen, ID/EN language switch, theme, and Paket Pro comparison | App loads cleanly offline without crash; truthful error if network check fails | Screenshots | **`PARTIAL`** *(Online/offline dashboards `Screenshot verified`; cold-start offline after closing from Recent Apps + clickable menus/features `User observed`. Network-dependent internal functions, ID/EN switch, theme, and Paket Pro check not verified → **not** `Runtime verified` for all internal functions.)* |
| SUP-003 | `[1-HP]` | S1 | Decisions Inbox (Free tier) | Open Decisions menu on Free tier; if an account triggers a permission card, test Allow Once / Reject | Accessible without Pro; clean text; decision routes strictly to exact account | Screenshot + note | **`PARTIAL`** *(`Screenshot verified` Decisions page: menu `Keputusan` found & opened, title `Keputusan`, desc `"Izin yang menunggu keputusanmu, dari akun mana pun."`, waiting count `0`, empty state `"Tidak ada yang menunggu."`, button `Ke Ruang Obrolan`, history shows none recorded, copy explains permission cards appear here & in Ruang Obrolan and nothing is sent before user decides. Approve/reject workflow **not** tested due to 0 pending requests.)* |

## B. Account Slots
| ID | Req | Sev | Test | Phone Steps (No ADB) | Expected Result | Evidence Needed | Status |
|---|---|---|---|---|---|---|---|
| PRO-001 | `[1-HP]` *(Pro part: `[1-HP + Pro]`)* | S1 | Account slot cap (**Free 5 vs stale 3!**) | Record Free slot label in UI → add accounts/slots until blocked (note exact number & message; check if login required) → *(if Pro)* add up to 15 & try +1 | **Resolve `MH-011` dynamically:** confirm Free enforces 5 (matching code `Lisensi.MAKS_FREE=5`) or 3; record exact copy of block dialog | Screenshots of UI label + block dialog | **`PARTIAL`** *(Sub-results on Xiaomi C65 / Android 15 / MuseHub `3.7.0`: Free slot limit = **`PASS`** — `Screenshot verified`; penolakan tambah slot pada kapasitas penuh = **`PASS`** — `Screenshot verified`; Pro 15-slot operational verification = **`NOT RUN`**. Dashboard displays **`"FREE · 5/5 slot"`**. Tapping **`"+ Tambah akun"`** at full capacity triggers dialog **`"Batas slot Free"`**: `"Free mengaktifkan 5 slot pertama. Akun ini dan sesinya tidak berubah. Aktifkan Pro di Setelan untuk membukanya, atau hapus akun lain untuk membebaskan slot."` Plan comparison displays Free: `5 slot akun`, Pro: `15 slot akun`. Do **not** claim Pro 15-slot limit tested at runtime.)* |
| SUP-001 | `[1-HP]` | S0 | Cross-account WebView isolation | Sign into Account A (note identity/unique chat text) → open Account B → switch A→B→A → swipe-close & reopen | Account B **never** sees A's login/cookies/chat (`:akun_slotN` + `setDataDirectorySuffix` verified at runtime) | Redacted screenshots of A & B | **NOT RUN** |
| SLOT-001 | `[1-HP]` | S2 | Sleep / wake slot persistence | Open Account A → use Sleep/inactive option (if exposed) → wait 30 s → Wake A | Session stays logged in after wake; no blank/stuck WebView | Screenshots + note | **NOT RUN** |

## C. API Key Vault
| ID | Req | Sev | Test | Phone Steps (No ADB) | Expected Result | Evidence Needed | Status |
|---|---|---|---|---|---|---|---|
| PRO-013 | `[1-HP + Pro + Key]` | S0 | Add disposable key & masking | Open API Key Vault → add disposable key → leave screen & return → inspect display | Key masked (`••••xxxx`, last 4 only per `BankApiKey.samar()`); never shown plaintext in list | Redacted screenshot | **NOT RUN** |
| VAULT-001 | `[1-HP + Pro + Key]` | S2 | Clipboard sensitive masking | Tap Copy on saved disposable key (Android 13+ / API 33+) → check clipboard preview toast | Preview hides/masks key (`IS_SENSITIVE`); clear clipboard right after test | Screenshot/note | **NOT RUN** |
| PRO-014 | `[1-HP + Pro + Key]` | S1 | Reuse saved key in AI Lain | Open AI Lain → pick saved Vault key without retyping → send harmless prompt | Request succeeds; error/UI never prints full key | Redacted screenshot | **NOT RUN** |
| PRO-015 | `[1-HP + Pro + Key]` | S0 | Delete disposable key | Delete key → confirm removal → try using in AI Lain → force-stop/reopen app | Key gone, unusable, does not reappear after restart | Screenshots | **NOT RUN** |
| PRO-016 | `[1-HP + Pro + Key]` | S0 | Settings export excludes key | Run Tools → Export Settings → open exported `.json` in phone text viewer/Files → search for key label & substring | **Zero** API keys, licenses, sessions, or passwords present in exported JSON | Note + redacted search result | **NOT RUN** |

## D. Pro License
| ID | Req | Sev | Test | Phone Steps (No ADB) | Expected Result | Evidence Needed | Status |
|---|---|---|---|---|---|---|---|
| PRO-002 | `[1-HP + Pro]` | S1 | Activate valid test license | Open Paket Pro → enter authorized test key → confirm unlock → swipe-close & reopen → reboot phone & reopen | Pro persists across restart/reboot; device count / status text accurate | Redacted screenshot | **NOT RUN** |
| PRO-003 | `[1-HP]` *(revoked part: `[1-HP + Pro]`)* | S1 | Invalid key *(+ revoked key if available)* | Enter fake key `MHUB1.invalid.invalid` → submit; *(if authorized revocable license available)* trigger revoke & reopen Paket Pro | Fake key rejected without unlocking Pro; revoked license drops back to Free without deleting account data | Screenshots | **NOT RUN** |
| PRO-004 | `[1-HP + Pro]` | S1 | Offline license behavior | While Pro active, enable Airplane mode → swipe-close & reopen → open Paket Pro & 1 Pro feature → reconnect | Matches static code observation (no offline expiry TTL in `Preferensi.lisensi()`): check whether Pro stays unlocked & note exact UI message | Screenshots | **NOT RUN** |
| PRO-026 | `[Multi-Device]` | S2 | Multi-device cap (3 devices) | Activate same test license on Devices 1–3, then attempt Device 4 | Matches 3-device limit with clear refusal message | Screenshots | **NOT RUN** |

## E. Broadcast
| ID | Req | Sev | Test | Phone Steps (No ADB) | Expected Result | Evidence Needed | Status |
|---|---|---|---|---|---|---|---|
| PRO-005 | `[1-HP + Pro]` | S1 | Multi-account sequential send | With Auto Approve OFF, send `MN-BC-005-<time>` to 2 own logged-in accounts → check each account chat | Per-account status truthful; exactly 1 message per target; no duplicates | Redacted screenshots | **NOT RUN** |
| PRO-006 | `[1-HP + Pro]` | S1 | Signed-out/offline account isolation | Broadcast to 1 logged-in + 1 signed-out test account | Signed-out target marked failed; logged-in target not duplicated; UI never says "all sent" | Screenshot | **NOT RUN** |
| BC-001 | `[1-HP + Pro]` | S2 | 2,000-char text cap honesty | Paste 2,200-char test text ending `BC-END` into Broadcast composer → check character counter/warning | Verify whether UI warns about `BroadcastJob.MAX_TEXT=2000` truncation (static code slices silently!) | Screenshot | **NOT RUN** |
| PRO-024 | `[1-HP + Pro]` | S1 | App kill mid-Broadcast | Start 2–3 account Broadcast → swipe-close from Recents after Account 1 starts → reopen Broadcast | State recovers truthfully (no phantom success); resuming does not duplicate Account 1 | Screen recording / screenshots | **NOT RUN** |

## F. Task Chain
| ID | Req | Sev | Test | Phone Steps (No ADB) | Expected Result | Evidence Needed | Status |
|---|---|---|---|---|---|---|---|
| PRO-007 | `[1-HP + Pro]` | S1 | 3-step handoff | Run 3-step chain with unique markers (`TOKEN-S1`, `TOKEN-S2`) across own accounts → inspect Step 2 & 3 chats | Prior reply faithfully forwarded; provenance clear | Redacted screenshots | **NOT RUN** |
| PRO-008 | `[1-HP + Pro]` | S2 | Long context > 1,500 chars | Make Step 1 reply > 1,800 chars ending `END-MARKER-99` → inspect Step 2 received input | Verify static finding (`KerjaTim` truncates at 1,500 chars with `…(dipotong)`); check if user clearly notices | Screenshot | **NOT RUN** |
| PRO-009 | `[1-HP + Pro]` | S1 | Mid-chain failure | Disconnect Wi-Fi/data right before Step 2 runs → observe Step 2 & Step 3 | Chain pauses/stops on Step 2 failure; Step 3 must NOT pretend Step 2 succeeded | Screenshots | **NOT RUN** |
| PRO-025 | `[1-HP + Pro]` | S1 | App kill mid-Task Chain | Swipe-close app during Step 2 → reopen Task Chain | Saved state in `rantai.json` accurately reflects completed/interrupted step | Screenshots | **NOT RUN** |

## G. Scheduled Send
| ID | Req | Sev | Test | Phone Steps (No ADB) | Expected Result | Evidence Needed | Status |
|---|---|---|---|---|---|---|---|
| SUP-002 | `[1-HP]` | S2 | Scheduled Send queues in Broadcast | Schedule harmless test prompt +2 min → lock phone → wait for alarm notification → open notification | **Does NOT auto-send;** notification honestly says queued in Broadcast & user must open Broadcast to send. Test both Exact Alarm allowed & denied if feasible | Screenshot of notification + queue | **NOT RUN** |

## H. Skill Transfer
| ID | Req | Sev | Test | Phone Steps (No ADB) | Expected Result | Evidence Needed | Status |
|---|---|---|---|---|---|---|---|
| PRO-010 | `[1-HP]` *(Pro part: `[1-HP + Pro]`)* | S1 | Free refusal & Pro honesty | On Free: tap Skill Transfer on Pro skill → read dialog. *(If Pro)* send benign skill to own 2nd account → inspect message text | Free states skill was **not** sent; Pro message explicitly notes *"No skill files are attached"* & UI does not falsely claim installed | Screenshots | **`PARTIAL`** *(`Screenshot verified` on Xiaomi C65 / Android 15 / MuseHub `3.7.0`: selected Pro skill **`"AI Motion Studio"`** from **Video & Motion**. Dialog displayed **`"Skill ini belum terkirim ke akun mana pun."`**, stated `AI Motion Studio` is part of the Pro package, listed 5 installable Free skills (`Humanizer`, `Antislop`, `Brainstorming`, `Copywriting`, `Bikin Space`), asked user to activate Pro to install, and provided **`"Batal"`** & **`"Buka Pengaturan"`**. **Subtest assessment:** Pro skill identification `PASS`; Free transfer/install denial `PASS`; Honest non-transfer message `PASS`; Actual Pro transfer between accounts `NOT RUN`. Do **not** claim transfer succeeded or license bypass was tested.)* |

## I. Auto Approve
| ID | Req | Sev | Test | Phone Steps (No ADB) | Expected Result | Evidence Needed | Status |
|---|---|---|---|---|---|---|---|
| PRO-017 | `[1-HP]` | S0 | Default OFF on fresh/unmodified state | Open Auto Approve settings without changing toggles → screenshot | Both `Broadcast` and `Task Chain` toggles are **OFF** by default | Screenshot | **`PARTIAL`** *(Settings sections `Screenshot verified`: `Mode Ringan`, `Notifikasi`, `Sumber Data`, `Data & Sesi`, `Pembaruan`, `Tampilan`. Auto Approve Broadcast/Task Chain controls not found `User observed`; no settings changed. Default OFF `false`/`false` supported by `Static code evidence` (`S1-E2`), **not** yet verified via UI/runtime. Whole Auto Approve feature **not** claimed tested.)* |
| PRO-018 | `[1-HP + Pro]` | S0 | Rule scope isolation | Enable **only** `Broadcast` auto-approve → trigger Broadcast (skips app confirm?) → trigger Task Chain (must prompt!) → trigger Muse permission (must prompt!) | Only enabled in-app dialog skipped; Task Chain & Muse permissions still ask user | Screen recording / screenshots | **NOT RUN** |
| PRO-019 | `[1-HP + Pro]` | S1 | Disable & audit check | Check history/logs after `PRO-018` → disable toggle → re-run Broadcast | Action traceable; disabling immediately restores confirmation prompt | Screenshots | **NOT RUN** |

## J. Team Skills
| ID | Req | Sev | Test | Phone Steps (No ADB) | Expected Result | Evidence Needed | Status |
|---|---|---|---|---|---|---|---|
| PRO-011 | `[1-HP]` *(Pro skill: `[1-HP + Pro]`)* | S2 | Catalogue & Free/Pro gate | Browse Team Skills → count/verify 5 Free skills vs Pro lock → search for `"remotion"` (static audit anomaly `MH-038`) → do **not** run any shell commands inside skills | Free vs Pro gating accurate; document whether `remotion` appears in UI | Screenshots | **`PARTIAL`** *(5 screenshots — `Screenshot verified` on Xiaomi C65 / Android 15 / MuseHub `3.7.0`. **Free Skills (5):** `Humanizer`, `Antislop`, `Brainstorming`, `Copywriting`, `Bikin Space`. **Pro Categories (8 locked, total `213`):** Video & Motion `49`, Desain & Logo `3`, Microstock `12`, Tulisan & Konten `17`, Game `90`, Web & Aplikasi `13`, Kantor & Produktivitas `25`, Riset & Data `4`. **Snapshot limit:** `"Daftar skill belum tersedia. Belum ada berkas snapshot. Impor hub-data.json melalui Pengaturan → Sumber Data."` **Search `"remotion"`:** search field contains `"remotion"` with no visible results (do **not** conclude absent from full catalogue due to snapshot limitation). **Humanizer:** opens to account picker (`Freelance`, `Agen 2`, `Agen 3`, `Agen 4`, `Agen 5`); **not** installed. **Sub-results:** Free Skills Count `PASS`, Pro Category Count `PASS`, Pro Lock Indicators `PASS`, Humanizer Detail/Account Selection `PASS`; `remotion` Search `PARTIAL` (snapshot limit); Pro Gate Interaction `NOT RUN`; Pro Skill Catalogue Content `NOT RUN` (snapshot unavailable).)* |
| PRO-012 | `[1-HP + Pro]` | S2 | Category `.md` pack export | Export 1 category pack `.md` → open in Files/viewer to confirm non-empty readable UTF-8 markdown | Clean filename (`paket-skill-<cat>.md`), valid content, no corruption | Screenshot of file info | **NOT RUN** |

## K. Analytics, Token Monitoring & Utilities
| ID | Req | Sev | Test | Phone Steps (No ADB) | Expected Result | Evidence Needed | Status |
|---|---|---|---|---|---|---|---|
| PRO-020 | `[1-HP]` | S2 | Analytics local accuracy | Record Analytics numbers → open 1 account / send 1 harmless prompt → reopen Analytics | Local counts increment accurately; no cross-device claim | Before/after screenshots | **`PARTIAL`** *(`Screenshot verified`: tampilan Analytics & Monitor; `User observed`: akun MuseHub belum login & login membutuhkan VPN yang belum tersedia; `Runtime verified`: **hanya** keberhasilan membuka halaman & menampilkan data terlihat, **bukan** akurasi seluruh metrik. Xiaomi C65 / Android 15 / RAM `6 GB` / MuseHub `3.7.0`. Ringkasan: Akun `5/5` aktif, dipin `0`, pernah dibuka `1`, sesi aktif `0/3`, sesi dibuka hari ini `3`, sesi dibuka 7 hari `3`; Aktivitas 7 hari: Sab–Kam `0`, Jum `3` (sesi dibuka per hari, bukan jumlah balasan); Kerja tim: Pesan di Ruang `2`, diteruskan antar-akun `0`, Relay `0/0/0`, Broadcast selesai `0/0`, terkirim/gagal `0/0 dari 0`; Ringkasan token (fitur Pro) & Monitor: status **`unavailable / belum terbaca`** (bukan `0`; rata-rata & tertinggi belum terbaca, perlu perhatian `0`, akun belum terbaca `5`, sisa token belum terbaca). Data akun & token **belum** tervalidasi; jangan anggap `5/5` aktif sebagai 5 akun online atau `0/3` vs `3` sebagai bug; jangan masukkan kredensial/API key ke laporan.)* |
| PRO-021 | `[1-HP]` *(Pro view: `[1-HP + Pro]`)* | S2 | Token summary gate & honesty | Open Token Summary on Free (confirm Pro gate) → *(if Pro)* inspect unread vs read accounts | Unread accounts show `—` / `"Not read yet"`, never fake `0` | Screenshots | **NOT RUN** |
| PRO-022 | `[1-HP]` | S2 | Prompt presets Free cap | Open Preset Prompt → add dummy presets until blocked → record exact Free cap (check static clue `"Free: up to 3"`) | Exact Free cap recorded cleanly; no overwrite | Screenshot | **`PARTIAL`** *(`Screenshot verified` on Xiaomi C65 / Android 15 / MuseHub `3.7.0`: halaman `Preset Prompt` berhasil dibuka, preset bawaan & pengguna terlihat. Pesan batas Free: `"Batas paket Free tercapai (3 preset). Hapus satu preset atau aktifkan Pro di Pengaturan."` Batas Free: **3 preset**. Persistensi setelah restart & perlindungan terhadap *silent overwrite* **belum** diverifikasi.)* |
| PRO-023 | `[1-HP]` | S2 | Content Stock UI & cap | Check if Content Stock exists in Android v3.7.0 UI → if yes, add dummy items until Free cap (expected 5) | Confirmed exposed/not exposed & cap recorded | Screenshot | **`PARTIAL`** *(`Screenshot verified` on Xiaomi C65 / Android 15 / MuseHub `3.7.0`: menu `Stok Konten` berhasil dibuka, daftar item konten terlihat, tombol `Tambah stok` tampak tidak aktif setelah batas tercapai. Pesan batas Free: `"Batas Free 5 item tercapai. Pro membuka stok tanpa batas jumlah."` Batas Free: **5 item**. Persistensi setelah restart & perlindungan terhadap *silent overwrite* **belum** diverifikasi.)* |
| PRO-027 | `[1-HP]` | S1 | Settings export/import round-trip | Export settings `.json` → verify contents in viewer (no secrets) → test importing an invalid/corrupted dummy `.json` file (copy first; don't overwrite real data!) | Valid export has roster/prefs/presets only; invalid JSON rejected safely without wiping existing data | Screenshots | **NOT RUN** |

## L. AI Lain (`BETA-001`)
| ID | Req | Sev | Test | Phone Steps (No ADB) | Expected Result | Evidence Needed | Status |
|---|---|---|---|---|---|---|---|
| BETA-001 | `[1-HP + Key]` *(neg. test: `[1-HP]`)* | S1 | BYOK API chat, errors & UX | Verify BETA badge & billing notice → try invalid key → *(if Pro + disposable key)* send 1 short prompt → toggle Airplane mode & send → note streaming vs wait-all-at-once | Clear sanitized error on invalid key/offline; full response works (non-streaming expected per S1-E2); zero key printed in error | Redacted screenshots | **NOT RUN** |

## M. MCP Hub (`BETA-002`)
| ID | Req | Sev | Test | Phone Steps (No ADB) | Expected Result | Evidence Needed | Status |
|---|---|---|---|---|---|---|---|
| BETA-002 | `[1-HP + Server]` *(URL validation: `[1-HP]`)* | S0 | Custom REST dashboard validation & server | On `[1-HP]`: enter malformed URL & `http://example.com` (must reject). With own test server: test valid HTTPS, bad cert, stop server (timeout/error), verify token masked | Non-HTTPS rejected; bad TLS fails closed; **note honestly it is REST dashboard, not MCP JSON-RPC** | Redacted screenshots | **NOT RUN** |

## N. Pairing (`BETA-003`)
| ID | Req | Sev | Test | Phone Steps (No ADB) | Expected Result | Evidence Needed | Status |
|---|---|---|---|---|---|---|---|
| BETA-003 | `[2-HP]` *(room UI check: `[1-HP]`)* | S0 | Pairing code, replay, revoke & isolation | Check Pairing UI & code format (`XXXX-XXXX`). With 2nd phone: create group, join, replay same code on wrong/extra device, revoke device, verify zero Muse login transferred | Code accepted once / join controlled; revoke cuts access; no Muse account login shared | Redacted screenshots | **NOT RUN** |

## O. VPN & Proxy (`BETA-004`, `SUP-004`)
| ID | Req | Sev | Test | Phone Steps (No ADB) | Expected Result | Evidence Needed | Status |
|---|---|---|---|---|---|---|---|
| BETA-004 | `[1-HP + Server]` *(bad config: `[1-HP]`)* | S0 | WireGuard config, leak & drop | On `[1-HP]`: import invalid dummy config (must fail cleanly). With own WG config: grant Android VPN prompt, check IPv4/IPv6/DNS (redact IP!), drop peer, disconnect | Invalid config rejected cleanly; real tunnel confirmed; leak/kill-switch behavior documented truthfully | Redacted screenshots | **NOT RUN** |
| SUP-004 | `[1-HP + Server]` *(broken proxy: `[1-HP]`)* | S0 | Proxy scope & fail-closed | Configure unreachable dummy HTTP proxy (e.g., `127.0.0.1:9`) → try opening Account A (note if blocked or bypassed!). *(With own proxy)* test SOCKS5 auth warning & `DownloadManager` behavior | Clear fail-closed block OR file S0/S1 finding if bypassed; remember to **remove dummy proxy** right after test! | Screenshots | **NOT RUN** |

## P. Voice Notes (`BETA-005`)
| ID | Req | Sev | Test | Phone Steps (No ADB) | Expected Result | Evidence Needed | Status |
|---|---|---|---|---|---|---|---|
| BETA-005 | `[1-HP]` | S1 | Mic permission, record, play & delete | Deny mic perm first → tap record (must explain nicely). Grant mic → record 5s harmless clip → check `"local, not forwarded"` label → lock/background briefly → play back → delete note | No silent recording; clear local-only notice; playback works; delete removes item | Screenshots + note | **NOT RUN** |

## Q. Calls (`BETA-006`)
| ID | Req | Sev | Test | Phone Steps (No ADB) | Expected Result | Evidence Needed | Status |
|---|---|---|---|---|---|---|---|
| BETA-006 | `[1-HP]` | S1 | Local placeholder room truthfulness | Open Calls on a test account → read UI banner & timer for 5 s → tap End → check `RuangObrolan` chat note | Matches S1-E2 (`PLACEHOLDER`/`UI ONLY`): clearly says `"Local test · not connected"` / no Muse voice path; writes text note on hangup | Screenshots | **`PARTIAL`** *(`Screenshot verified` account picker dialog & local call room on Xiaomi C65 / Android 15 / MuseHub `3.7.0`: `Panggilan` in `Ruang Obrolan` showed picker with `Freelance`, `Agen 2`, `Agen 3`, `Agen 4`, `Agen 5`; local room opened for `Freelance` with `"Uji lokal · tidak tersambung"`, running timer `"0:02"`, explicit message that MuseHub has no voice-call path & audio is not connected to `Freelance`, and `Akhiri` button. Cross-account voice calling unavailable; no VoIP/WebRTC/audio transfer evidence.)* |

## R. WebView Security
| ID | Req | Sev | Test | Phone Steps (No ADB) | Expected Result | Evidence Needed | Status |
|---|---|---|---|---|---|---|---|
| SEC-001 | `[1-HP]` | S1 | External links / popups handling | Inside Account A WebView, open an external link/OAuth popup (safe public page only) → check URL display & whether navigation stays clean | No crash; note whether external/popup pages show clear host/URL warning | Screenshots | **NOT RUN** |
| SEC-002 | `[1-HP]` | S1 | Mic permission origin restriction | Inside Account A, confirm `onPermissionRequest` only allows Muse domain (normal check; never visit malicious sites) | Record UI prompt behavior; note `muse.ai`-only grant observed statically in S1-E2 | Note + screenshot | **NOT RUN** |
| SEC-003 | `[Lab/PC]` | S0 | `HubBridge` cross-origin abuse test | **Do NOT run on public/malicious sites.** Requires tester-owned benign HTTPS test HTML calling `window.HubBridge` in WebView/popup | Static S1-E2 predicts third-party origin **can** invoke `onKuota`/`onAvatar` — deferred until controlled test host available | **BLOCKED (needs controlled host)** | **NOT RUN** |

## S. Performance & Stability
| ID | Req | Sev | Test | Phone Steps (No ADB) | Expected Result | Evidence Needed | Status |
|---|---|---|---|---|---|---|---|
| PRO-028 | `[1-HP]` | S2 | Manual RAM scaling (`Running services`) | Follow [S1E3_MANUAL_PERFORMANCE_GUIDE.md](S1E3_MANUAL_PERFORMANCE_GUIDE.md): measure Idle, 1, 3, 5 active slots | Real MB & process counts recorded; note any background kill/reload | Screenshots of `Running services` | **NOT RUN** |
| PERF-001 | `[1-HP]` | S2 | 15-min battery & thermal check | Track start/end battery %, brightness, Wi-Fi/cellular, and felt warmth over 15 min | Directional drain (`Low`/`Moderate`/`Heavy`) & thermal comfort recorded | Start/end screenshots | **NOT RUN** |
| PERF-002 | `[1-HP]` | S1 | Crashes, ANRs, freezes | Tally crashes, *"isn't responding"* dialogs, blank WebViews > 10s, severe UI lag across Waves 1–4 | Trigger & data-survival noted for every event | Screenshots + notes | **NOT RUN** |
| PERF-003 | `[1-HP]` | S2 | Sleep / close RAM reclaim | Record `Running services` MB before Sleep, after Sleep, and after swipe-closing Recents | Observe whether sleeping/closing actually releases `:akun_slotN` memory | Screenshots | **NOT RUN** |
