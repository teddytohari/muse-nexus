# S1-E2 — Account Process Isolation, Cookie, Proxy & VPN Audit

**Evidence class:** **A — Artifact inspected** (`AndroidManifest.xml`, `HubApplication.java`, `Slot.java`, `AccountActivity.java`, `AccountRuntime.java`, `PindahSesi.java`, `VpnProxy.java`, `MesinVpn.java`).  
**Critical Question A:** *Apakah 15 proses akun benar-benar memiliki WebView storage yang terisolasi?*  
**Verdict (Static):** **YES at the OS/WebView data-directory level** — each slot runs in its own dedicated process and calls `WebView.setDataDirectorySuffix("akun-slotN")` in `HubApplication.onCreate()`. **However**, runtime verification (`SUP-001`), multi-process RAM testing (`PRO-028`), and failure handling if `setDataDirectorySuffix` throws remain **`NOT RUN`**.

---

## 1. Process-Per-Slot & WebView Storage Isolation

| Mechanism | Code Evidence | Assessment |
|---|---|---|
| 15 dedicated slot activities | `AndroidManifest.xml` (lines 163–206): `.Slot1Account`–`.Slot15Account`, `exported="false"`, `android:process=":akun_slot1"`–`":akun_slot15"` | Strong OS-level process boundary |
| Slot mapping | `Slot.kelasUntuk(1..15)` → `Slot1Account.class`–`Slot15Account.class`; each overrides `slot()` returning `1..15` | Clean, unambiguous mapping |
| WebView directory suffix | `HubApplication.onCreate()` (line 15) calls `WebView.setDataDirectorySuffix(suffixUntukProsesIni())` → `"utama"` for main process, `"akun-slotN"` for `:akun_slotN` → folder `app_webview_akun-slotN` | **Separates `CookieManager`, `WebStorage`, IndexedDB, localStorage, and HTTP cache per slot** on Android 9+ (`minSdkVersion=28`) |
| Silent exception handling | `HubApplication.onCreate()` lines 16–17: `catch (Throwable th) {}` | **MINOR–MEDIUM RISK:** if `setDataDirectorySuffix` ever threw, WebView could silently share the default directory with zero user warning (unlikely since it executes before any WebView creation, unless OEM/library touches WebView early) |
| Shared `filesDir` files | App metadata (`roster`, `preferensi.json`, `bank-api-key.json`, `broadcast/`, `rantai/`, `diagnostik`) live inside the same app UID `filesDir` | Expected for single-UID multi-process Android apps; **warning:** concurrent writes from `:akun_slotN` and main process without cross-process file locking risk race conditions on non-atomic JSON files (`preferensi.json`, `jadwal-kirim.json`, `vpn-proxy` store) |

---

## 2. Cookie & Session Storage / Portability (`AccountActivity` & `PindahSesi`)

- **Export (`AccountActivity.kumpulkanCookie()` + `PindahSesi.enkripsi()`):**
  - Reads cookies from that slot process's isolated `CookieManager` for domains allowlisted in `PindahSesi.DOMAIN_DIIZINKAN` (`muse.ai`, `meta.com`, `facebook.com`, `instagram.com`).
  - Encrypts `.mhsesi` export with `PBKDF2WithHmacSHA256` (`210,000` iterations) + `AES/GCM/NoPadding` (256-bit key, 16 B salt, 12 B IV, 128-bit tag, `AAD = "MHSESI1"`). Minimum password length `10` chars.
  - **Caveat noted in UI itself:** Android `CookieManager.getCookie()` does not expose `HttpOnly`, `SameSite`, or expiry attributes, so exported cookies default to `httpOnly=false`, `kedaluwarsa=0`, `Domain=.<root>`.
- **Import (`AccountActivity.imporSesiKeSlot()` + `tanamCookie()`):**
  - Calls `cookieManager.removeAllCookies(...)` **before** planting imported cookies (prevents mixing old & new account cookies inside that slot).
  - Validates domain allowlist, cookie name characters, and cookie value characters (`;`, `\r`, `\n`, `\0` rejected — prevents header injection).
  - Attempts to delete source `.mhsesi` file and internal copy after planting (honestly tells user if OS prevents deleting source file).
- **Download Manager cookie forwarding (`AccountRuntime.java:1592`):**
  - Copies `CookieManager.getInstance().getCookie(url)` into `DownloadManager.Request` header for `http`/`https` downloads so authenticated media downloads succeed.
  - **Risk note:** `DownloadManager` runs outside the account WebView process and bypasses WebView `ProxyController` overrides (potential proxy/IP mismatch on media downloads; verify dynamically in `SUP-004`).

---

## 3. Proxy & VPN Isolation (`VpnProxy`, `VpnProxyActivity`, `MesinVpn`)

- **WebView proxy override:**
  - `HubApplication.onCreate()` calls `VpnProxyActivity.pasangProxyTersimpan(this)` in **every** process (`utama` AND each `:akun_slotN`), which resolves the slot-specific proxy via `proxyUntukSlot(ctx, slotProsesIni())` and calls `VpnProxy.terapkanKeWebView()` via reflection on `androidx.webkit.ProxyController`.
  - Bypass rules hardcoded: `localhost`, `127.0.0.1`.
  - **Proxy auth:** `AccountRuntime.jawabAuthProxy()` checks `host.equalsIgnoreCase(proxy.host.trim())` before supplying credentials to `HttpAuthHandler` (good!).
  - **Known gap:** `ProxyController` applies to WebView; **`DownloadManager` and `HttpURLConnection` calls in `Preferensi`, `McpHub`, `BridgePublik`, `AiLainActivity` must be checked dynamically** to verify whether they obey per-account proxy or bypass via direct `ProxySelector` / direct connection (`SUP-004`). Also `ProxyConfig` cannot authenticate SOCKS5 in WebView.
- **Device-wide VPN (`MesinVpn`):**
  - Uses `com.wireguard.android.backend.GoBackend$VpnService` (`BIND_VPN_SERVICE`, `exported=false`) + `libwg-go.so` (`arm64-v8a` & `x86_64`, Full RELRO + PIE + NX).
  - Bytecode verification confirmed `MesinVpn$2.run()` resets `sibuk = false` and calls `kabari()` on both normal and exception paths.
  - **Gap:** VPN is **device-wide** (not per-account), and real external peer leak/kill-switch behavior (`IPv4`, `IPv6`, `DNS`) remains **`NOT RUN` (`BETA-004`)**.

---

## 4. Lessons & Mandatory Controls for MUSE NEXUS

1. **Fail closed on WebView isolation failure:** Never swallow `setDataDirectorySuffix()` errors silently; refuse opening a 2nd account slot if isolation cannot be confirmed.
2. **Enforce cross-process file locking** (or route all shared DB/config writes through a single coordinator process / SQLite WAL / ContentProvider) instead of direct multi-process JSON writes.
3. **Avoid cookie-based session portability by default** (`TM-04`); prefer official OAuth/API tokens.
4. **Disclose exact proxy scope** (`WebView` vs `DownloadManager` vs API HTTP client) and test fail-closed behavior dynamically.
5. **Measure RAM ceiling** of process-per-slot architecture before adopting it in MUSE NEXUS (`PRO-028` / Open Decision #1 & #4).
