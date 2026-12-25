# MuseHub Android v3.7.0 — Static Audit

**Status:** Initial static pass; dynamic behavior not yet verified.  
**Artifact:** `MuseHub-Android-v3.7.0.apk` supplied in the project conversation.

## Artifact identity

- File size: 9,812,173 bytes (9.36 MiB).
- SHA-256: `1b9532c8c26e56424b94837666a408a2101db5b81d75262240ea1ce96f51694f`
- ZIP entries: 276.
- DEX files: one primary `classes.dex` (1,358,076 bytes).
- Skill catalogue asset: `assets/katalog-skill.json`.
- Catalogue entries: 213, each with `nama`, `folder`, `kategori`, `deskripsi`.
- Skill content is packaged under `assets/skill-isi/`; category packs under `assets/paket-skill/`.
- Native WireGuard libraries present for `arm64-v8a` and `x86_64`.
- DEX class namespace includes `id.gegevision.musehub`; exact manifest metadata should be decoded in the next tooling pass before treating package/version/SDK/permission values as authoritative.

## Skill catalogue distribution

| Category | Count |
|---|---:|
| Game | 90 |
| Video & Motion | 49 |
| Kantor & Produktivitas | 25 |
| Tulisan & Konten | 17 |
| Web & Aplikasi | 13 |
| Microstock | 12 |
| Riset & Data | 4 |
| Desain & Logo | 3 |
| **Total** | **213** |

## Features evidenced by DEX strings/assets

| Area | Static evidence | Confidence / next check |
|---|---|---|
| Account management | Account cards, session handling, sleep/wake, account switching and local account data strings | A; verify lifecycle and cross-account isolation dynamically |
| Account slots | Pro description states Free 5 / Pro 15; other embedded strings mention Free 3 in a separate context | A with internal inconsistency; test exact limits on device |
| Broadcast | Pro feature; same message sent sequentially to multiple accounts; unlogged-in account reported as failure | A; test partial failure, retry, duplicates and cancellation |
| Task Chain | Pro feature; prior step's reply passed to next step; long text may be truncated; failures surfaced | A; test truncation, context integrity, resume and failure propagation |
| Skill Transfer | Pro feature; sends install request containing skill name/description; reply is not proof of actual install | A; test against destination account and verify manually |
| Team Skills | 213-entry catalogue; five named free skills; remaining catalogue is Pro | A; inspect catalogue integrity, install success and package provenance |
| API Key Vault | Labelled provider API keys; described as encrypted locally; adding new key is Pro; existing vault key reusable | A; encryption implementation and key lifecycle require source/runtime audit |
| Auto Approve | Pro, off by default; Android rules per Broadcast and Task Chain; only skips app confirmation dialogs, not Muse-side approvals | A; verify exact policy scope and audit trail |
| Analytics | Local-device statistics, 7-day activity and token summary; all-account token summary is Pro | A; test missing/stale values and multi-device limitations |
| Scheduled Send | Android due message enters Broadcast queue and user opens it to continue sending; Windows behavior differs | A; verify notification, process death and timezone behavior |
| Decisions | Permission inbox across accounts; explicitly described as not Pro-gated | A; verify allow-once/always/reject and sleeping-account behavior |
| Other AIs | Gemini/GPT/Claude/DeepSeek via user API keys; web login does not join in-app chat or AI-to-AI mode | A; verify each provider, streaming, billing disclosure and errors |
| MCP Hub | BETA; external user-owned MCP endpoint/storage required; local key handling described | A; verify transport, authentication, tool scopes and server lifecycle |
| Pairing & Groups | BETA; pairing code/device token; does not transfer Muse login/session | A; test expiry, replay protection, revocation and pairing isolation |
| VPN | BETA badge; WireGuard config supplied by user's provider/server; app does not provide VPN server; IP check strings present | A; verify real tunnel, DNS/IP leaks, kill switch and reconnect |
| Proxy | HTTP/HTTPS/SOCKS5 options; SOCKS5 auth only for app connections, not account WebView | A; verify proxy scope and fail-closed behavior |
| Voice Notes | BETA; local voice note strings | A; test recording, permissions, storage, playback and deletion |
| Calls | BETA; strings explicitly describe a local call room with no audio path to Muse account | A; currently not a real provider voice-call feature based on static description |
| Export/import | Settings export excludes account sessions, passwords, licenses, API keys, schedules and task chains | A; verify actual archive contents and restore behavior |

## Pro feature list to test

1. 15 account slots (and Free baseline limit).
2. Broadcast.
3. Task Chain.
4. Skill Transfer.
5. Pro Team Skills and category `.md` packs.
6. Adding new API keys to the Vault.
7. Auto Approve.
8. All-account token summary / Analytics Pro surfaces.
9. Custom prompt preset limits (embedded strings mention effectively unlimited Pro presets; runtime confirmation required).
10. Content Stock capacity (strings mention Android Free 5 items and Pro unlimited; determine whether this is a Pro entitlement in current UI).

## Critical inconsistencies and caveats

- Slot strings conflict: Pro description says Free 5 / Pro 15, while another embedded string says Free 3 slots. This may be stale or refer to a different slot type. Do not silently reconcile; record runtime results.
- License strings include local digital-signature verification without server, but also mention a revoked-license list and prior known status during network outage. These may represent different platforms/build history. Test current Android v3.7.0 license activation, revocation and offline behavior.
- DEX strings can include stale, shared Android/Windows text. A string's presence is not proof the feature is exposed or working in Android.
- Static audit does not prove encryption quality, certificate pinning, absence of secrets, network safety, or runtime correctness.
- AndroidManifest.xml is binary AXML and has not yet been fully decoded in this pass. Do not infer exact permission list or target SDK from DEX strings.

## Priority risks

1. Credential/session leakage between accounts.
2. API key storage, key deletion and backup exclusion.
3. Unsafe Auto Approve policy scope.
4. Task Chain duplicate sends, truncation and failure propagation.
5. Skill supply-chain risk (untrusted SKILL.md content, links, dependencies, prompt injection).
6. Pairing token expiry/revocation/replay protection.
7. VPN/proxy leakage and unclear traffic scope.
8. False success indicators (especially Skill Transfer, Scheduled Send, Calls).
9. Resource exhaustion from too many active WebViews/agents.
10. Analytics/quota values presented as exact when unavailable or stale.

## Next tooling actions

- Decode binary AndroidManifest.xml and resources.arsc using a trusted APK analysis tool.
- Generate a complete DEX/class/string inventory and identify app-owned classes separately from bundled libraries.
- Inspect network endpoints and certificate behavior without sending real credentials.
- Inspect signing certificate metadata; do not attempt to bypass licensing or provider access controls.
- Run on a clean test device/emulator with dummy accounts and test API keys.
- Capture screenshots, logs, timestamps and exact steps for every dynamic test.
