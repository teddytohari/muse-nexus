# MUSE NEXUS Stage 1 — Threat Model

**Date:** 2026-12-25 (UTC)  
**Scope:** Security & privacy threat analysis for (1) auditing MuseHub Android v3.7.0 and competitors, and (2) defining mandatory clean-room security guardrails for MUSE NEXUS (Android-first, Kotlin + Jetpack Compose, local-first).  
**Status:** Design-phase threat model (`C — Inference` / architecture controls). Controls must be validated by tests before release.

---

## 1. Trust Boundaries & Assets

### Protected Assets
1. User provider API keys (Gemini, OpenAI, Anthropic, DeepSeek, etc.)
2. Provider OAuth tokens & refresh tokens
3. Isolated browser-session cookies / IndexedDB / localStorage (if any browser-session adapter is approved later)
4. Device pairing tokens & encryption keys
5. Local conversation history, task chains, schedules, content stock, voice notes
6. Audit trail logs & permission grants
7. User-supplied VPN (`WireGuard`) private keys & proxy credentials
8. Exported backup/settings archives

### Trust Boundaries
- **TB-1 (Account Boundary):** Account A storage/cookies/WebView/context MUST NOT leak to Account B.
- **TB-2 (App ↔ External Provider API):** Official HTTPS API/OAuth endpoints vs untrusted network paths.
- **TB-3 (App ↔ Untrusted Content):** Skills (`SKILL.md`), MCP servers, tool outputs, prompts, web pages, and repo files are **untrusted data** (Rule 9).
- **TB-4 (App ↔ Local Device/OS):** Android Keystore, Auto Backup, shared storage, notifications, deep links, exported components, `adb`.
- **TB-5 (App ↔ Companion Device):** Pairing codes, LAN/relay transport, device tokens.
- **TB-6 (Policy Boundary):** Human explicit approval vs Auto Approve rules vs external provider-side permissions.

---

## 2. Threat Register (All Required Surfaces)

| ID | Surface | Threat Scenario (STRIDE) | Impact | Likelihood | Required Mitigation (MUSE NEXUS) | Verification Test |
|---|---|---|---|---|---|---|
| TM-01 | **Account isolation** | Shared WebView `CookieManager`, `WebStorage`, cache, or HTTP client leaks Account A session/data into Account B (**Information Disclosure / Spoofing**) | Critical (S0) | High (if WebView multi-profile unavailable) | Separate encrypted app directories / `WebView` `Profile` API (check Android/WebView version support — Open Decision #4); isolated OkHttp cookie jars & DB partitions keyed by `accountId`; fail closed (refuse 2nd concurrent session) if OS WebView cannot isolate cleanly. | `SUP-001`, sec-isolation suite |
| TM-02 | **Credentials & OAuth tokens** | Plaintext tokens in `SharedPreferences`, SQLite, crash reports, or `logcat` (**Information Disclosure**) | Critical (S0) | Medium | Store secrets strictly via Android Keystore-backed AEAD (AES-256-GCM; hardware-backed when available); zero tokens in logs; use PKCE + OS Custom Tabs for OAuth (no embedded password harvesting); never collect/store user passwords directly. | Static scan + `adb logcat` grep + backup inspection |
| TM-03 | **API keys (Vault)** | Key exposed in UI after save, retained after deletion, leaked in error body, or copied into Android Auto Backup (**Information Disclosure / Tampering**) | Critical (S0) | Medium | One-way masked display after save; zeroization/deletion of key material + Keystore alias on delete; redacting HTTP interceptor strips `Authorization`, `x-api-key`, query keys from logs/errors; exclude vault store from `allowBackup`/`dataExtractionRules`. | `PRO-013`–`016` |
| TM-04 | **Cookies & portable sessions** | Exported/imported session cookie file acts as bearer credential; theft grants full account takeover; may violate provider ToS (**Elevation / Spoofing**) | Critical (S0) | High | Do **not** build cookie export/import by default. If any browser-session adapter is approved after legal review (Open Decision #3), isolate it, require explicit consent, avoid silent cross-device session transfer, and mark credentials non-exportable unless user explicitly opts in with strong KDF (Argon2id/scrypt + AEAD). | Design gate + `TM-04` review |
| TM-05 | **Skill supply chain** | Malicious `SKILL.md` contains prompt injection, hidden instructions to exfiltrate API keys/files, deceptive links, or unsafe shell commands (**Tampering / Elevation / Info Disclosure**) | Critical (S0) | High | Treat all skills as **untrusted data**. Wrap skill text in explicit delimited context; strip/reject executable scripts unless sandboxed; require checksum/SHA-256 + provenance metadata + user diff preview before install; support version pinning & rollback; block path traversal (`../`) in pack extraction. | `PRO-011`, `PRO-012`, prompt-injection test fixture |
| TM-06 | **MCP supply chain & tool execution** | Malicious/compromised MCP server returns poisoned tool schemas, SSRF URLs, huge payloads, or invokes destructive tools silently (**Elevation / DoS / Tampering**) | Critical (S0) | High | Enforce HTTPS + valid TLS (reject self-signed unless explicitly pinned for local dev); deny-by-default per-tool scoped grants with expiry; show exact tool arguments & target account before mutating calls; validate JSON schemas & enforce response byte/time limits; redact MCP auth tokens; never execute tools from untrusted prompt instructions alone. | `BETA-002` |
| TM-07 | **Device pairing & groups** | Low-entropy pairing code brute-forced; captured code replayed; stale paired device retains access after revoke; pairing accidentally syncs login cookies (**Spoofing / Elevation**) | High (S1) | Medium | Use CSPRNG high-entropy short-lived codes (e.g., >= 128-bit token in QR / rate-limited PIN with 60–120s TTL + single-use nonce); bind session to device keypair; immediate server/local revocation list; **never** transfer provider logins/cookies over pairing. | `BETA-003` |
| TM-08 | **VPN & Proxy** | Account traffic bypasses configured proxy (e.g., SOCKS5 auth not applied to WebView); IPv4/IPv6/DNS leaks on WireGuard drop; cleartext HTTP traffic; SSRF to `localhost`/LAN (**Information Disclosure / Spoofing**) | Critical (S0) | High | Document exact scope per transport; enforce **fail-closed** (block navigation/API call if selected proxy or tunnel is unavailable); disable `usesCleartextTraffic`; warn explicitly if WebView cannot honor proxy auth; protect WireGuard private keys in Keystore; never silently fall back to direct network. | `BETA-004`, `SUP-004` |
| TM-09 | **Exports / Imports (Backup)** | Settings export accidentally includes secrets/sessions/licenses; malicious import archive triggers Zip Slip (`../`), JSON bomb, or corrupts DB (**Info Disclosure / Tampering / DoS**) | High (S1) | Medium | Strict allowlist serializer for settings export (never denylist); explicit archive schema version + HMAC/signature or encrypted container for optional secret backup; reject Zip Slip, symlinks, oversize entries, and invalid schemas **atomically** in staging before DB commit. | `PRO-016`, `PRO-027` |
| TM-10 | **Auto-approval** | Over-broad auto-approve skips destructive sends, external mutations, or provider-side permission cards; silent actions with no trail (**Repudiation / Tampering / Elevation**) | Critical (S0) | High | **OFF by default.** Never auto-approve provider-side security/tool/payment permissions or destructive deletions. Scope strictly per rule + workflow + target account + expiry/count cap. Emit immutable audit event for every auto-approved action. Emergency global kill switch. | `PRO-017`–`019` |
| TM-11 | **Local files & media** | Voice notes, downloaded videos, `.md` packs, or DB temp files written to world-readable storage or orphaned after user deletion (**Information Disclosure**) | Medium (S2) | Medium | Store internal artifacts in app-private storage (`filesDir`/`noBackupFilesDir`); use `MediaStore` only when user explicitly exports to gallery; encrypt sensitive local DB (Open Decision #5 — SQLCipher evaluation); verify hard delete + temp-file cleanup on account/note removal. | `BETA-005`, `PRO-012` |
| TM-12 | **Audit logs** | Logs omit critical security actions (repudiation) OR leak secrets/prompts/PII into log files (**Repudiation / Information Disclosure**) | High (S1) | Medium | Structured append-only local audit log recording `event_id`, `ts_utc`, `actor` (`user`/`auto_rule_id`), `account_id`, `action`, `target`, `outcome`, `error_code` — **without** raw API keys, tokens, cookies, or full sensitive prompts by default. Enforce size rotation and user-export redaction. | `PRO-019` + log-redaction test |
| TM-13 | **Multi-agent / prompt injection** | Reply from Account A or web page injects instructions into Account B during Task Chain or Broadcast fan-out (**Tampering / Elevation**) | High (S1) | High | Separate system instructions from prior-agent/external output using structured envelopes with provenance metadata (`source_account_id`, `untrusted: true`); never auto-execute tool calls or skill installs solely from chained text; cap fan-out depth & concurrency to limit blast radius. | `PRO-007`–`009` + prompt-injection test |
| TM-14 | **App lock / physical access / UI spoofing** | Unattended unlocked phone exposes multi-account chats; overlay/tapjacking tricks approval tap in Decisions (**Spoofing / Info Disclosure**) | Medium (S2) | Low–Medium | Optional biometric/`BiometricPrompt` app lock; `FLAG_SECURE` option for sensitive Vault/export screens; `filterTouchesWhenObscured` on approval buttons; clean text rendering (no HTML injection) in Decisions cards. | UI & tapjacking check |
| TM-15 | **Status truthfulness & DoS** | False "success" on Skill Transfer/Scheduled Send/Calls misleads user; unbounded WebViews/parallel agents cause OOM/ANR/thermal throttling (**DoS / Repudiation**) | High (S1) | High | Explicit state machine (`queued`, `running`, `awaiting_confirmation`, `sent_request`, `verified`, `failed`, `unknown`); never claim `verified` from a chat reply alone; resource-aware concurrency scheduler bounded by device RAM tier. | `PRO-010`, `PRO-028`, `BETA-006` |

---

## 3. Compliance & Policy Boundaries (Non-Negotiable)

- **No bypasses:** Never bypass CAPTCHAs, rate limits, authentication, licensing, or provider terms of service.
- **No unauthorized code copying:** Clean-room implementation only unless exact commit, license, notices, and dependency licenses are verified.
- **Repository hygiene:** Never commit API keys, cookies, license keys, signing keystores, proprietary APKs, or unredacted session captures.
- **Repository privacy reminder:** `teddytohari/muse-nexus` is currently `PUBLIC`; confirm with product owner whether to make it `PRIVATE` before adding deeper audit findings or PoC configs.
