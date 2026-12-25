# S1-E2 — WebView & JavaScript Bridge Security Audit (`window.HubBridge`)

**Evidence class:** **A — Artifact inspected** (`AccountRuntime.java`, `Kuota.java`, JADX `1.5.7`).  
**Target:** `id.gegevision.musehub` v3.7.0.  
**Critical Question E:** *Apakah `HubBridge` memiliki pembatasan origin dan validasi input yang memadai?*  
**Verdict:** **NO — Origin restriction is MISSING on `HubBridge`**, and input validation is partial (`onKuota`/`onAvatar` accept unauthenticated calls from any page navigated inside the account WebView or popup WebView).

---

## 1. Exposure Surface (`addJavascriptInterface`)

`AccountRuntime` registers `new JembatanKuota()` under JS global **`window.HubBridge`** at **two** locations:
1. Main account WebView — `AccountRuntime.configure(WebView)` (line 1652).
2. **Every popup WebView** opened via `WebChromeClient.onCreateWindow(...)` (line 1693) — **including third-party OAuth/redirect/external pages**.

There is **no** use of `WebViewCompat.addWebMessageListener(..., allowedOriginRules)` and **no** removal of `HubBridge` when navigating away from `muse.ai`.

---

## 2. Method-by-Method Audit (`AccountRuntime.JembatanKuota`)

| `@JavascriptInterface` Method | Origin Check | Input Validation | Side Effects | Risk Rating |
|---|---|---|---|---|
| `onKuota(String)` (line 550) | **NONE** | JSON parsed via `Kuota.Model.dariPayloadBridge()` (clamps percentages `0..100`, truncates strings `60..80` chars); **however**, `tangkapan` branch only checks `str.indexOf("tangkapan") != -1` and writes raw `tangkapan.teks` (not explicitly capped natively!) | Writes `Diagnostik.tulis(filesDir, slot, source, text, ts)`; overwrites `kuotaModel`; fires `Notifikasi.tokenMauHabis()`; calls `tulisStatus()` | **HIGH** — any third-party page in WebView/popup can spoof quota, trigger fake low-token notifications, or write arbitrary text into `Diagnostik` logs |
| `onAvatar(String)` (line 583) | **NONE** | Calls `AccountRuntime.isMuseAvatarUrl(str)` (line 269): requires `https://`, non-empty host with `.`, rejects `localhost`, `.local`, and RFC-1918/loopback/link-local IPv4 (`10.*`, `127.*`, `0.*`, `172.16-31.*`, `192.168.*`, `169.254.*`). **Does NOT restrict to Muse/Meta CDN domains or block IPv6 `[::1]`.** | Overwrites `Roster.Entri.avatarUrl`, saves roster, deletes `avatar-cache-slotN.jpg` | **MEDIUM** — arbitrary public HTTPS URL can be injected as account avatar (tracking pixel / SSRF-like client fetch) |
| `onCacheSiap()` (line 610) | **NONE** | No arguments | Invokes `selesaikanMuatUlang()` on main handler | **LOW** — nuisance reload state transition from untrusted frame |
| `onBlobChunk(String id, String b64)` (line 620) | **NONE** | Requires `id` to exist in native `blobJalan` map (created by native download trigger); decodes Base64; checks **`Unduhan.terlaluBesar(total + len)`** | Writes decoded bytes to temp file; deletes & fails on overflow or decode error | **LOW–MEDIUM** — unguessable/native-only `id` limits cross-origin trigger, though `id` is exposed to JS page context |
| `onBlobSelesai(String id)` (line 643) | **NONE** | Requires `id` in `blobJalan`; verifies `total == expectedLen` when `expectedLen > 0` | Calls `simpanBerkasUnduhan(...)` | **LOW–MEDIUM** |
| `onBlobGagal(String id, String reason)` (line 669) | **NONE** | Requires `id` in `blobJalan` | Closes/deletes temp file, records failure reason | **LOW** |

---

## 3. Related WebView Configuration Audit (`AccountRuntime.configure`)

| Setting / Callback | Observed Value | Assessment |
|---|---|---|
| `setJavaScriptEnabled(true)` | Main + popup WebViews | Required for modern web apps; heightens impact of missing `HubBridge` origin checks |
| `setDomStorageEnabled(true)` / `setDatabaseEnabled(true)` | Enabled (main) / DOM only (popup) | Standard for web chat apps |
| `setAcceptThirdPartyCookies(webView, true)` | Enabled on main + popup | Increases cross-site tracking/cookie exposure (likely needed for Meta/SSO logins) |
| `setJavaScriptCanOpenWindowsAutomatically(true)` / `setSupportMultipleWindows(true)` | Enabled on main + popup | Combined with `HubBridge` added to every popup, any popup gains bridge access |
| `setAllowFileAccess` / `setAllowUniversalAccessFromFileURLs` | Not overridden | Relies on Android `targetSdkVersion=34` safe defaults (`allowFileAccess=false`) |
| `onReceivedSslError` | Not overridden | Relies on default WebView cancel behavior (fails closed on bad TLS — good!) |
| `onPermissionRequest` (line 1731) | **Origin-checked!** Only grants `AUDIO_CAPTURE` if `AccountRuntime.hostMuse(origin)` **and** `RECORD_AUDIO` OS permission granted; else `deny()` | **GOOD** — proper contrast showing `HubBridge` could have used the same `hostMuse` check or `addWebMessageListener` |
| `onReceivedHttpAuthRequest` → `jawabAuthProxy()` (line 1548) | Checks `host.equalsIgnoreCase(proxy.host.trim())` before calling `httpAuthHandler.proceed(...)` | **GOOD** — avoids sending proxy credentials to unrelated hosts |
| `SKRIP_PENGAMAT` (`Kuota.java:13`) | Injected only when `hostMuse(url)` on `onPageFinished`; scrapes Next.js `fetchSubscriptionAction` hash from `/_next/static/` & posts to `/` (`credentials: 'include'`), fallback DOM `MutationObserver` | **FRAGILE / PRIVACY NOTE** — attaches up to `24,000` chars of page/RSC text (`tangkapan.teks`) and pushes via unorigin-scoped `HubBridge.onKuota` |
| `SKRIP_JAGA_BLOB` | Injected on every `onPageFinished` (main **and** popup) | Runs on non-Muse domains too; intercepts `URL.createObjectURL` up to `512 MiB` registry |

---

## 4. Recommendations for MUSE NEXUS (Clean-Room Design)

1. **Never use `addJavascriptInterface` for privileged bridges** when `WebViewCompat.addWebMessageListener` with explicit `allowedOriginRules` is supported.
2. **Never attach internal bridges to popup/external WebViews** or OAuth login tabs.
3. **Require strict allowlisted schemas, byte caps, and origin validation** on every JS → native message, and never write unbounded page text directly into persistent diagnostic logs.
4. **Restrict avatar/resource URL fetches** to explicit domain allowlists + block IPv4 **and** IPv6 private/loopback ranges (`::1`, `fc00::/7`, `fe80::/10`, IPv4-mapped `::ffff:127.0.0.1`).
5. **Avoid fragile internal Next.js Server Action scraping** for core quota telemetry in MUSE NEXUS; prefer official API `usage` responses or label quota `unknown`.
