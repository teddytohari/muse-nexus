# S1-E2 — Beta Feature Implementation Audit (`id.gegevision.musehub` v3.7.0)

**Evidence class:** **A — Artifact inspected** (JADX `1.5.7` decompilation + `dexdump` cross-check).  
**Runtime status:** **`BETA-001`–`BETA-006` remain `NOT RUN`.** Classifications below describe **static code implementation completeness**, NOT runtime pass/fail status.

---

## Classification Summary

| ID | Beta Feature | Static Classification | Primary Classes | Server / External Dependency |
|---|---|---|---|---|
| BETA-001 | **AI Lain** | **`IMPLEMENTED`** (non-streaming REST only) | `AiLain`, `AiLainActivity`, `BankApiKey` | User BYOK → Gemini / OpenAI / Anthropic / DeepSeek official REST APIs |
| BETA-002 | **MCP Hub** | **`PARTIALLY IMPLEMENTED`** (custom REST dashboard, **not** MCP JSON-RPC) | `McpHub`, `McpHubActivity`, `KunciAman` | User-owned custom HTTP/HTTPS backend (`/v1/stats`, `/v1/tasks`, `/v1/events`, `/v1/records`) |
| BETA-003 | **Pairing & Groups** | **`IMPLEMENTED`** (relay client; plaintext local token) | `Pairing`, `PairingActivity`, `BridgePublik` | `https://musehub-relay-publik.gegemail.workers.dev` |
| BETA-004 | **VPN (WireGuard)** | **`IMPLEMENTED`** (client engine bundled; real provider untested) | `MesinVpn`, `VpnProxy`, `VpnProxyActivity`, `GoBackend`, `libwg-go.so` | User-supplied WireGuard peer config; IP checks `api.ipify.org`, `ipwho.is/` |
| BETA-005 | **Voice Notes** | **`IMPLEMENTED`** (local-only recording/playback) | `RuangActivity` (`MediaRecorder` `.m4a`) | None (strictly local; explicitly labelled not forwarded) |
| BETA-006 | **Calls** | **`PLACEHOLDER`** / **`UI ONLY`** (local timer room, no audio/network) | `PanggilanActivity` | None (explicitly discloses no voice path to Muse) |

---

## Detailed Evidence Per Feature

### 1. AI Lain (`BETA-001`) — **`IMPLEMENTED`** (non-streaming)
- **Classes & methods:**
  - `AiLain`: `PENYEDIA` (`gemini`, `openai`, `anthropic`, `deepseek`), `validasiTambah`, `modelSah`, `kunciSah`, `urlRequest`, `headerRequest`, `badanRequest`, `parseJawaban`, `pesanGalat`, `encodeRegistry`/`decodeRegistry`.
  - `AiLainActivity`: HTTP execution (`HttpURLConnection`, connect timeout `15000 ms`, read timeout `60000 ms`, lines 844–885), key lookup from `BankApiKey`, `WebView` display (`setJavaScriptEnabled(true)` at line 895).
- **Endpoints:**
  - `https://generativelanguage.googleapis.com/v1beta/models/<model>:generateContent`
  - `https://api.openai.com/v1/chat/completions`
  - `https://api.anthropic.com/v1/messages`
  - `https://api.deepseek.com/chat/completions`
- **Limitations:** Reads full response body into `StringBuilder` with **no streaming SSE**, **no explicit response-size cap**, and `MAKS_TOKEN_JAWAB = 1024`, `MAKS_RIWAYAT_KIRIM = 24`, `MAKS_PESAN = 8000`.

### 2. MCP Hub (`BETA-002`) — **`PARTIALLY IMPLEMENTED`** *(mislabeled vs standard MCP)*
- **Classes & methods:**
  - `McpHub`: `panggil(url, token, method, path, body)`, `ambilLive`, `parse`, `buatTugas`, `ubahStatusTugas`, `tulisCatatan`, `urlSah`.
  - `KunciAman`: Keystore AES-256-GCM storage for endpoint URL + Bearer token (`mcp-hub-config.json`).
  - `McpHubActivity`: UI dashboard.
- **Finding:** **Not a standard Model Context Protocol (JSON-RPC 2.0 `tools/list`, `tools/call`, SSE, or stdio) client.** It implements a custom REST API client against `/v1/stats`, `/v1/tasks`, `/v1/events`, `/v1/records/{ns}/{key}`.
- **Security gaps:**
  - No per-tool permission grant or confirmation boundary inside `McpHub`.
  - `McpHub.panggil()` does **not** enforce `urlSah()` internally (relies on callers).
  - Unbounded `BufferedReader.readLine()` loop (`sb.append(line)`) — DoS/OOM risk from oversized server response.
  - `urlSah()` allows `http://` for `localhost`/`127.0.0.1`, though manifest `usesCleartextTraffic=false` blocks cleartext on Android 9+ without NSC override.

### 3. Pairing & Groups (`BETA-003`) — **`IMPLEMENTED`**
- **Classes & methods:**
  - `Pairing`: `ALFABET` (31 chars), `PANJANG_KODE = 8`, `buatKode(SecureRandom)` (~39.6 bits), `muat`/`simpan` (`SharedPreferences("pairing")`), `tokenBridge`, `simpanTokenBridge`, `resetTokenBridge`, `pakaiTokenPerangkat`.
  - `BridgePublik`: `URL_BAWAAN = https://musehub-relay-publik.gegemail.workers.dev`, `buatRuang` (`POST /v1/rooms`), `gabung`/`gabungDenganKode` (`POST /v1/rooms/{id}/join`), `kirim`/`ambil` messages (`POST`/`GET /v1/rooms/{id}/messages`), `buatTokenPerangkat` (`POST /v1/devices`), `daftarPerangkat` (`GET /v1/devices`), `cabutPerangkat` (`POST /v1/devices/{id}/revoke`).
  - `PairingActivity`: UI calling `BridgePublik` with `tokenBridge()`.
- **Security / Design observations:**
  - Does **not** transfer Muse login cookies/sessions (honest separation).
  - `BridgePublik.bacaSemua()` caps response at `2,000,000` chars and handles `Retry-After` headers.
  - **Gap:** `bridge-token.txt` is stored in **plaintext** inside `filesDir` (NOT Keystore-encrypted; see [KEY_VAULT_IMPLEMENTATION_AUDIT.md](../security/KEY_VAULT_IMPLEMENTATION_AUDIT.md)).
  - **Gap:** Code expiry & single-use replay enforcement live server-side on `musehub-relay-publik.gegemail.workers.dev` and **cannot** be verified from APK alone (`BETA-003`).

### 4. VPN (WireGuard) (`BETA-004`) — **`IMPLEMENTED`**
- **Classes & methods:**
  - `MesinVpn` (`implements Tunnel`): `nyalakan()`, `matikan()` (bytecode-verified `finally` resets `sibuk = false`), `statistik()`, `handshakeTerakhir()`, `onStateChange()`.
  - `GoBackend` (`com.wireguard.android.backend.GoBackend$VpnService`, `BIND_VPN_SERVICE`, `exported=false`) + `libwg-go.so` (`arm64-v8a` & `x86_64`, PIE + Full RELRO + NX).
  - `VpnProxyActivity`: encrypted config persistence via Android Keystore (`AES/GCM/NoPadding`).
- **Limitations:** Real external WireGuard provider config, DNS/IPv6 leak behavior, and tunnel-drop kill-switch behavior are **unverified** (`BETA-004` still `NOT RUN`).

### 5. Voice Notes (`BETA-005`) — **`IMPLEMENTED`** (local only)
- **Classes & methods:** `RuangActivity` (`MediaRecorder`, `checkSelfPermission("android.permission.RECORD_AUDIO")`, request code `71`, records `.m4a` at 44.1 kHz / 96 kbps to `filesDir/.../suara-<ts>.m4a`).
- **Truthfulness:** Message text explicitly states `"Voice note BETA (local, not forwarded)"` / `"Pesan suara BETA (lokal, tidak diteruskan)"`.
- **Limitations:** Requires dynamic check (`BETA-005`) for backgrounding, audio interruption, storage limit, and whether message deletion removes the underlying `.m4a` file.

### 6. Calls (`BETA-006`) — **`PLACEHOLDER`** / **`UI ONLY`**
- **Classes & methods:** `PanggilanActivity` (163 lines total).
- **Evidence:** Contains **zero** `AudioRecord`, `MediaRecorder`, `AudioTrack`, `WebRTC`, socket, or HTTP API calls. Runs a 500 ms `Handler` timer displaying `"Local test · not connected"` and `"BETA. Local call room on this device. Muse has no voice-call path to the account, so no audio is connected to <name>."` On hangup (`akhiriPanggilan()`), appends a text note `"Local call with <name> ended · <duration>"` into `RuangObrolan`.
- **Assessment:** Honest placeholder UI; **not** a voice call feature. MUSE NEXUS must **not** advertise provider voice calling unless a real supported audio endpoint exists.
