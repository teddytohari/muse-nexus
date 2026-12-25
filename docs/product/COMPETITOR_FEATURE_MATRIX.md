# Competitor Feature Matrix — Six-Product Comparison

**Last updated:** 2026-12-25 (UTC)  
**Rule adherence:**
- Separates **APK/artifact-inspected evidence (`A`)** from **public README/release-note claims (`B`)**, **inferences (`C`)**, and **unknowns (`U`)**.
- **Rule 4:** Distinguishes MuseHub Android `v3.7.0` from Windows/Electron (`v3.4.7`).
- **Rule 5:** Distinguishes MuseDeck inspected APK `0.3.7` from supplied/GitHub `0.4.0` release notes.
- **Rule 7 & 8:** Records exact license/provenance gate status as of 2026-12-25; **no code reused** in Stage 1.

---

## 1. Identity, Version & License Provenance

| Product | Inspected APK Version / SHA-256 (Prior/Starter Kit) | Latest Public Release Observed (2026-12-25, Class B) | Public Repo & SPDX License (Class B) | Root `NOTICE` | Reuse Gate Status |
|---|---|---|---|---|---|
| **MuseHub** | Android `v3.7.0` / `1b9532c8...51694f` (matches `v3.7.0` release body) | `v3.7.0` (Windows setup/portable + Android APK; Electron still `3.4.7`) | `andikachr/muse-hub-releases` — **NONE** (source unpublished) | N/A | **PROHIBITED** (closed source; clean-room only) |
| **Muse Switcher** | `1.9.7` / `08e75506...2945b5` | `v1.9.7` (2026-12-23; no `.sha256` asset for Android APK) | `lucaisgrowing/muse-switcher` — **MIT** (`a6bd6b67...`) | None | **BLOCKED** pending APK-to-commit proof + dependency audit |
| **Muse Workspace** | beta APK / `93247196...8498c8` | Desktop `v0.7.0`; Android `android-v0.1.0-beta11` (`MuseWorkspace-beta.apk` + `Apache-2.0.txt`) | `ncholis/muse-workspace` — **MIT** (`95c8c632...`) | None | **BLOCKED** pending exact beta tag match + dependency audit |
| **Multi.Agent** | `0.5.0` / `4620f9d3...071d0` | `v0.9.14` (2026-12-24; Android + iOS + desktop + extension) | `ldjx7/multi-agent-account-manager` — **Apache-2.0** (`840e09c8...`, updated from prior "not retrieved") | None | **BLOCKED** pending full LICENSE review, `0.5.0` vs `v0.9.14` mapping & dependency audit |
| **Musenatix Free** | `1.1.3` / `5aa6971c...8531a0` | `v1.1.4` (2026-12-21) | `fnatyx/musenatix` — **NONE** (HTTP 404) | N/A | **PROHIBITED** (no license grant) |
| **MuseDeck** | `0.3.7` / `c8f26fbe...2f8bb` | `v0.4.0` (2026-12-21; `SHA256SUMS.txt` published for `v0.3.7` & `v0.4.0`) | `moccalatte/muse-deck` — **MIT** (`3335fc69...`) | None | **BLOCKED** pending `SHA256SUMS` check + dependency audit; **do not confuse `0.3.7` vs `0.4.0`** |

---

## 2. Feature Matrix (Separated by Evidence Type)

Legend: **A** = APK/DEX/asset string observed (not runtime-proven) | **B** = public README / release-note claim | **U** = unknown / not verified in inspected artifact.

| Capability | MuseHub Android `v3.7.0` | Muse Switcher `1.9.7` | Muse Workspace (Android beta) | Multi.Agent `0.5.0` (latest `v0.9.14` B) | Musenatix Free `1.1.3` | MuseDeck `0.3.7` (`0.4.0` notes separated) |
|---|---|---|---|---|---|---|
| **Isolated multi-account profiles** | **A** (cards/sessions; slot conflict Free 3 vs 5) / **B** (Free 5, Pro 15) | **A/B** (isolated containers, switching) | **B** (account board; Android WebView multi-profile dependency) | **A/B** (multi-provider profiles, WebView isolation) | **A/B** (account slots) | **A** (`0.3.7` isolated profiles) |
| **Sleep / wake / warm slots** | **A** (sleep/wake strings) | **U** | **U** | **U** | **A/B** (warm slots — memory/battery cost risk) | **A** (`0.3.7` sleep/wake) |
| **Cookie / session import-export** | **B** (README "Pindah Sesi" encrypted file — Android v3.7.0 **U**) | **B** (encrypted backup, WebDAV sync) | **B** (no auto standalone-session sync w/ desktop) | **A/B** (cookie import/export — bearer-cred risk) | **A/B** (session recovery) | **A** (`0.3.7` encrypted backup) |
| **Broadcast / relay / group chat** | **A** (Broadcast Pro, sequential) | **A/B** (group-chat / commander) | **B** (Smart Groups 2–50, relay fan-out) | **A/B** (group discussion) | **A/B** (Muse Talk, Floating Dock) | **U** (`0.4.0` notes: **B** separate) |
| **Task Chain / scheduling** | **A** (Task Chain Pro; Android Scheduled Send enters queue only) | **U** | **B** (task scheduling) | **U** | **U** | **U** |
| **Skills catalogue & transfer** | **A** (213 entries in `katalog-skill.json`, 5 Free, Transfer Pro) | **A/B** (`SKILL.md` management) | **B** (skills/prompts) | **U** | **U** | **U** |
| **API Key Vault / Other AIs** | **A** (Vault Pro add; Gemini/GPT/Claude/DeepSeek Beta) | **B** (provider presets) | **U** | **A/B** (multi-provider profiles) | **U** | **U** |
| **MCP Hub / plugins** | **A** (BETA, user-owned endpoint) | **A/B** (MCP/plugin handling; desktop gateway/bridge in notes) | **U** | **U** | **U** | **U** |
| **Approvals / Decision Inbox / Auto Approve** | **A** (Decisions free; Auto Approve Pro, default OFF) | **A/B** (auto-approval risk noted) | **B** (approvals) | **U** | **A/B** (approval automation) | **A** (`0.3.7` Decision Inbox, manual approvals, Agent Radar) |
| **Analytics / quota tracking** | **A** (local 7-day stats; all-account token summary Pro) | **B** (quota/handoff, usage analytics) | **B** (quota monitoring) | **A/B** (quota checks) | **U** | **A** (`0.3.7` Agent Radar heuristics — not ground truth) |
| **VPN (WireGuard) / IP check** | **A** (BETA; native WG libs `arm64-v8a`/`x86_64`; IP check; **B** Win loopback only) | **U** | **U** | **U** | **A/B** (VPN/IP checks) | **A** (`0.3.7` built-in WireGuard, fail-closed claim; **U** leak test) |
| **Per-account Proxy** | **A** (HTTP/HTTPS/SOCKS5; SOCKS5 auth not for WebView) | **B** (per-account proxy in README) | **U** | **A/B** (per-account proxy) | **U** | **U** (global vs per-account **U**) |
| **Pairing / companion sync** | **A** (BETA; pairing code/token, no Muse login transfer) | **B** (E2EE mobile sync/relay) | **B** (desktop/mobile separate sessions) | **B** (browser extension companion) | **U** | **U** |
| **Voice Notes / Calls** | **A** (BETA local Voice Notes; Calls local room, **no Muse audio path**) | **B** (media pipeline in notes) | **U** | **U** | **U** | **U** |
| **App Lock / Privacy / Downloads** | **B** (`v3.7.0` notes: large video to gallery) | **U** | **B** (export) | **U** | **U** | **A** (`0.3.7` app lock, privacy controls, downloads) |
| **Windows / Desktop parity notes** | **B** (floating approval, tray, exe installer, extension control — **not Android!**) | **B** (macOS/Windows native desktop + Android APK) | **B** (desktop `v0.7.0` ≠ Android beta11) | **B** (desktop + iOS + Android + ext) | Android-only releases visible | **B** (Tauri desktop + Android `0.3.7`/`0.4.0`) |

---

## 3. Differentiating Opportunities for MUSE NEXUS (Class C — Design Targets)

All six products share blind spots that MUSE NEXUS should solve natively rather than cloning competitor UI:

1. **Unified Capability Registry** — Machine-readable contract declaring what each provider/account actually supports (streaming, tool calling, vision, official API vs browser session, quota telemetry availability).
2. **Truthful State Machine & Provenance** — Never claim "installed", "sent", or "connected" from chat replies or heuristics alone; record `requested` vs `confirmed` vs `unknown`.
3. **Dissent-Preserving Multi-Agent Workflows** — Separate fan-out relay from independent reasoning; attach source account ID and preserve conflicting outputs instead of collapsing them.
4. **Resource-Aware Concurrency Scheduler** — Enforce live RAM/battery/thermal budgets rather than exposing raw unlimited WebView/warm-slot toggles.
5. **Least-Privilege Security Model** — Default-deny MCP/tool grants, scoped expiring Auto Approve rules, fail-closed proxy/VPN warnings, encrypted allowlisted exports, no casual cookie sharing.
6. **Verified Honest Telemetry** — Label unavailable or stale quotas as `unknown` instead of fabricating numbers.

---

## 4. Platform Separation Reminders
- **MuseHub:** Android `v3.7.0` ≠ Windows `v3.7.0` ≠ Electron `v3.4.7`.
- **MuseDeck:** Inspected APK `0.3.7` ≠ `0.4.0` release notes/APK (not yet inspected).
- **Muse Workspace:** Desktop `v0.7.0` ≠ Android `0.1.0-beta11` (`MuseWorkspace-beta.apk`).
- **Multi.Agent:** Inspected APK `0.5.0` ≠ latest `v0.9.14`.
