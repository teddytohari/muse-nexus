# MuseHub Android v3.7.0 — S1-E1 Static Binary & Manifest Audit

**Executed:** 2026-12-25 (UTC)  
**Branch:** `stage1/reverse-engineering-audit`  
**Artifact location (local temp only, NOT committed):** `/tmp/musehub-audit/MuseHub-Android-v3.7.0.apk`  
**Source:** Official GitHub Release `andikachr/muse-hub-releases`, tag `v3.7.0`, asset `MuseHub-Android-v3.7.0.apk`  
**Evidence class:** **A — Artifact inspected** (static tooling run in VM).  
**Dynamic tests:** **NOT RUN** (no device, emulator, test accounts, or API keys attached).

> **Legal & hygiene boundary:** No proprietary APK, `.so`, decompiled code, or skill `.md` body is committed to this repository. No license bypass or modification was performed.

---

## 1. Artifact Integrity Gate

| Check | Expected | Observed | Result |
|---|---|---|---|
| File size | `9,812,173` bytes | `9,812,173` bytes | **PASS (exact match)** |
| SHA-256 | `1b9532c8c26e56424b94837666a408a2101db5b81d75262240ea1ce96f51694f` | `1b9532c8c26e56424b94837666a408a2101db5b81d75262240ea1ce96f51694f` | **PASS (exact match)** |
| ZIP entries | `276` | `276` | **PASS** |
| Zip alignment (4-byte) | Aligned | `zipalign -c -v 4` OK | **PASS** |
| Path-traversal entries (`..` or leading `/`) | `0` | `0` | **PASS** |

---

## 2. Signing Certificate Metadata (`apksigner 0.9`)

| Field | Observed Value |
|---|---|
| Verification result | **`Verifies`** |
| Signature schemes | `v1`: `false`, `v2`: `false`, **`v3`: `true`**, `v3.1`: `false`, `v4`: `false`, SourceStamp: `false` |
| Number of signers | `1` |
| Signer DN | `CN=Muse Hub, O=Gege Vision, C=ID` |
| Key algorithm & size | `RSA`, `4096` bits |
| Certificate SHA-256 digest | `9cdb026c601521f15bbe5848ab3db869c9abc94af65c939e15303ffd26ee363b` |
| Public key SHA-256 digest | `215319a784e2ae73decd5dad5ed8f0ef578a48ec85e3469cdc644cac055b807d` |
| `META-INF/` files present | `MANIFEST.MF`, `MUSEHUB-.SF`, `MUSEHUB-.RSA` (JAR files present; Android `minSdkVersion=28` verifies via Scheme v3) |

**Finding:** Confirms release-key signing (Gege Vision, RSA-4096), NOT an Android Debug certificate. Matches public README claim (Class B) that v3.6.0+ uses a Gege Vision release key.

---

## 3. Decoded `AndroidManifest.xml` & `resources.arsc` (`aapt2 2.19-11948202`)

### 3.1 Package & SDK Versions
- `package` (`applicationId`): **`id.gegevision.musehub`**
- `versionCode`: **`71`**
- `versionName`: **`3.7.0`**
- `minSdkVersion`: **`28`** (Android 9 Pie)
- `targetSdkVersion`: **`34`** (Android 14)
- `compileSdkVersion`: **`34`** (Android 14)
- `application` class: `.HubApplication`
- `application` label: `Muse Hub`
- `locales`: `--_--` (UI text is stored in DEX strings rather than localized `strings.xml`; `resources.arsc` holds only 4 shortcut strings: `pintasan_broadcast`, `pintasan_pengaturan`, `pintasan_rantai`, `pintasan_ruang`)

### 3.2 Application Security Flags
| Flag | Value | Assessment |
|---|---|---|
| `android:allowBackup` | **`false`** | Good — Android Auto Backup disabled |
| `android:usesCleartextTraffic` | **`false`** | Good — cleartext HTTP blocked by default platform policy |
| `android:extractNativeLibs` | **`false`** | Good — modern page-aligned packaging |
| `android:hardwareAccelerated` | `true` | Standard for WebView |
| `android:debuggable` | Not declared (defaults `false`) | Good — release build |
| `network_security_config.xml` | **Absent** | Relies on platform defaults (`usesCleartextTraffic=false`, system CAs only; no pinning declared in XML) |
| `data_extraction_rules.xml` / `backup_rules.xml` | **Absent** | Relies on `allowBackup=false` (verify Android 12+ device-transfer behavior dynamically if needed) |

### 3.3 Requested Permissions (7 Total)
1. `android.permission.INTERNET`
2. `android.permission.ACCESS_NETWORK_STATE`
3. `android.permission.RECORD_AUDIO` (for Voice Notes / Calls)
4. `android.permission.POST_NOTIFICATIONS`
5. `android.permission.SCHEDULE_EXACT_ALARM` (for Scheduled Send)
6. `android.permission.RECEIVE_BOOT_COMPLETED` (`.JadwalKirimReceiver`)
7. **`android.permission.REQUEST_INSTALL_PACKAGES`** — High-privilege permission used for in-app APK self-updater checking `api.github.com/repos/andikachr/muse-hub-releases/releases/latest` (DEX strings state it checks release SHA-256 before install; runtime enforcement **NOT YET VERIFIED**).

### 3.4 Component Surface (`exported` counts)
- **`android:exported="true"`:** **`1`** (`.MainActivity` — `MAIN`/`LAUNCHER` + `res/xml/shortcuts.xml` with 4 shortcuts: `ruang`, `broadcast`, `rantai`, `pengaturan`)
- **`android:exported="false"`:** **`43`**, including:
  - ContentProvider `.PenyediaBerkas` (`authorities="id.gegevision.musehub.berkas"`, `grantUriPermissions=true`)
  - Receiver `.JadwalKirimReceiver` (`BOOT_COMPLETED`)
  - Service `com.wireguard.android.backend.GoBackend$VpnService` (`permission="android.permission.BIND_VPN_SERVICE"`, action `android.net.VpnService`)
  - **15 isolated account slot activities:** `.Slot1Account`–`.Slot15Account`, each bound to its own **dedicated Android process** `:akun_slot1`–`:akun_slot15` (`launchMode=singleTop` / `1`, `configChanges=0x0fb0`)
  - 25 other internal feature activities (`.RuangActivity`, `.PengaturanActivity`, `.SkillActivity`, `.McpHubActivity`, `.BroadcastActivity`, `.RantaiActivity`, `.MonitorActivity`, `.SesiActivity`, `.KeputusanActivity`, `.TransferSkillActivity`, `.FiturProActivity`, `.BankApiKeyActivity`, `.AlatActivity`, `.PresetPromptActivity`, `.JadwalKirimActivity`, `.PairingActivity`, `.AiLainActivity`, `.VpnProxyActivity`, `.PanggilanActivity`, `.WorkspaceActivity`, `.RuangAkunActivity`, `.AnalitikActivity`, `.LaporBugActivity`, `.LogUnduhanActivity`, `.DiagnosticsActivity`).

**Architectural insight for MUSE NEXUS:** Running 15 slot activities in 15 separate processes (`:akun_slot1`–`:akun_slot15`) provides hard process-level `WebView` data-directory separation on Android 9+ (`minSdkVersion=28`), **at the cost of significant RAM overhead** when multiple slots are awake simultaneously (must be benchmarked in `PRO-028` / Track 4).

---

## 4. DEX Class & Package Inventory (`dexdump`, build-tools `35.0.0`)

Single `classes.dex` (`1,358,076` bytes), **`1,132` unique class descriptors**:

| Package Prefix | Class Count | Share | Role |
|---|---:|---:|---|
| `id/gegevision` | `740` | 65.4% | App-owned code (`id.gegevision.musehub`) |
| `androidx/webkit` | `240` | 21.2% | WebView compat (`ProfileStore`, `ProxyController`, `CookieManagerCompat`, etc.) |
| `org/chromium` | `74` | 6.5% | `support_lib_boundary` interfaces |
| `com/wireguard` | `60` | 5.3% | WireGuard Android backend/config/crypto |
| `androidx/collection` | `17` | 1.5% | Lightweight collection utilities |
| `com/android` | `1` | 0.1% | `com/android/tools/r8/RecordTag` |
| **Total** | **`1,132`** | **100.0%** | **Very lean: zero Compose, OkHttp, Retrofit, Firebase, Ads, or Play Billing SDKs** |

---

## 5. Native Libraries (`libwg-go.so`) & ELF Hardening (`readelf`)

| ABI | File | Size (bytes) | SHA-256 | Type / Machine | Hardening | `NEEDED` |
|---|---|---:|---|---|---|---|
| `arm64-v8a` | `lib/arm64-v8a/libwg-go.so` | `3,365,264` | `68730e8c81b613113249574e22838fd6ce9b1c4da2be2f5fe7c71d651e32b005` | `DYN` (PIE), `AArch64` | `GNU_RELRO` + `BIND_NOW` + `SYMBOLIC`, `GNU_STACK` = `RW` (NX) | `liblog.so`, `libdl.so`, `libc.so` |
| `x86_64` | `lib/x86_64/libwg-go.so` | `3,606,928` | `2793e254ac34ec4df86450866fd924a26b9b9e96cc7ba5f6379badd432da1e76` | `DYN` (PIE), `X86-64` | `GNU_RELRO` + `BIND_NOW` + `SYMBOLIC`, `GNU_STACK` = `RW` (NX) | `liblog.so`, `libdl.so`, `libc.so` |

Note: `libwg-go.so` represents ~6.97 MiB of the 9.81 MiB APK (~71% of native/compressed payload).

---

## 6. Assets & Skill Supply-Chain Scan

| Asset Group | Count | Notes |
|---|---:|---|
| `assets/katalog-skill.json` | `1` (`213` entries) | Schema keys: `['deskripsi', 'folder', 'kategori', 'nama']`; category counts match starter kit exactly (Game 90, Video & Motion 49, Kantor & Produktivitas 25, Tulisan & Konten 17, Web & Aplikasi 13, Microstock 12, Riset & Data 4, Desain & Logo 3) |
| `assets/skill-isi/*.md` | **`214`** | **Anomaly:** 1 extra file not listed in `katalog-skill.json`: **`assets/skill-isi/remotion.md`** |
| `assets/paket-skill/*.md` | `8` | One `.md` pack per category (`desain-logo.md`, `game.md`, `kantor-produktivitas.md`, `microstock.md`, `riset-data.md`, `tulisan-konten.md`, `video-motion.md`, `web-aplikasi.md`) |
| `assets/avatar/` | `8` | Bundled avatar assets |
| `assets/fonts/` | `4` | `Baloo2.ttf`, `PlusJakartaSans-Regular.ttf`, `PlusJakartaSans-Bold.ttf`, `PlusJakartaSans-OFL.txt` |
| Other | `2` | `assets/banner-mejastok.png`, `assets/logo-mejastok.png` |

**Automated content-risk scan across `assets/skill-isi/*.md` (counts only; no proprietary content dumped):**
- Files containing `http://`/`https://` URLs: **`72 / 214`** (top hosts: `github.com` 43, `create.roblox.com` 27, `www.remotion.dev` 19, `api.memegen.link` 16, `localhost` 13, `docs.unity3d.com` 9, `dev.epicgames.com` 9, `arxiv.org` 5, `www.w3.org` 4, `theasc.com` 4).
- Files containing shell/script keywords (`curl`, `wget`, `bash`, `sh -c`, `rm -rf`, `powershell`, `eval(`, `exec(`): **`42 / 214`**. (Keyword presence ≠ malware — many appear in dev/game/video guides — but confirms why MUSE NEXUS `TM-05` treats all skills as untrusted data.)

---

## 7. Targeted DEX String Pool Findings (NOT Runtime Proof)

### 7.1 Crypto Primitives Referenced
- `AndroidKeyStore`, `AES/GCM/NoPadding`, `PBKDF2WithHmacSHA256`, `SHA256withECDSA`.
- **Caveat:** String presence does **not** prove every Vault secret uses Keystore AES-GCM, safe IV generation, or strong PBKDF2 iteration counts. Control-flow audit (`jadx`) or dynamic testing (`PRO-013`–`016`) is still required.

### 7.2 WebView Isolation & JS Bridge
- References `CookieManager`, `androidx.webkit.ProfileStore`, `androidx.webkit.ProxyController`, `WebViewFeature`.
- Injected JS references **`window.HubBridge`** (e.g., blob stream handling up to `512*1024*1024`). **Security note:** Verify `@JavascriptInterface` method scoping and origin checks in any future `jadx` / dynamic review so untrusted pages cannot invoke privileged native actions.

### 7.3 Embedded HTTPS Endpoints
- **AI provider APIs (user BYOK):**
  - `https://generativelanguage.googleapis.com/v1beta/models/`
  - `https://api.openai.com/v1/chat/completions`
  - `https://api.anthropic.com/v1/messages`
  - `https://api.deepseek.com/chat/completions`
- **App backend / Cloudflare Workers:**
  - `https://musehub-feedback.gegemail.workers.dev` (`/v1/heartbeat`, `/v1/licenses/activate`, `/v1/licenses/cek`, `/v1/licenses/claim`, `/v1/licenses/revoked`, `/v1/reports`)
  - `https://musehub-relay-publik.gegemail.workers.dev`
- **IP check / updater / storefront:**
  - `https://api.ipify.org?format=json`, `https://ipwho.is/`
  - `https://api.github.com/repos/andikachr/muse-hub-releases/releases/latest`
  - `https://lynk.id/gegevision/5l65mq59kxnq`, `https://lynk.id/gegevision/q3xqwm0d7pl6`
- **Cleartext `http://` literals:** Only generic `'http://'` prefix check and an `androidx.webkit` Chromium comment string (`http://crbug.com/483041824`).

### 7.4 Clarification Clues for Both Critical Conflicts (Dynamic Confirmation Still Required)
1. **Free 3 vs 5 slots (`MH-011`):**
   - Active enforcement/error/onboarding strings in `classes.dex` consistently state **Free 5 slots / Pro 15 slots** (`"Free keeps the first 5 slots active..."`, `"The Free plan holds 5 accounts..."`, `"PRO · 15 slot"`).
   - The `"Free plan (3 slots)"` / `"Paket Free (3 slot)"` string appears paired with `"and Pro via a local license key, no server check"` — strongly suggesting **stale historical/changelog copy** (`C — Inference`).
   - Separately, `"Ready-made templates for Room and Broadcast. Free: up to 3 ("` refers to **Preset Prompt** limits, not account slots!
   - **Rule 3 status:** Remains **OPEN** until confirmed dynamically on device via `PRO-001`.
2. **Local signature vs server revocation (`MH-012`):**
   - DEX contains **both** legacy local-signature descriptions **and** live Cloudflare Worker endpoints (`/v1/licenses/activate`, `/v1/licenses/cek`, `/v1/licenses/claim`, `/v1/licenses/revoked`) plus `SHA256withECDSA` and `DICABUT_TTL_MS`.
   - Runtime testing (`PRO-002`–`PRO-004`, `PRO-026`) is still **NOT RUN**.

---

## 8. Remaining Static Limitations
- `jadx` / `apktool` are not installed in this VM; method-level control flow (e.g., exact Keystore alias/cipher params, `HubBridge` exposed methods, SHA-256 verification enforcement in self-updater, exact `Slot*Account` quota enforcement constant) has **not** been inspected.
- No dynamic tests (`PRO-001`–`028`, `BETA-001`–`006`, `SUP-001`–`004`), network captures, or memory benchmarks have been executed.
