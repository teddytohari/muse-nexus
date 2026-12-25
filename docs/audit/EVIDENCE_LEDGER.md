# MUSE NEXUS Stage 1 — Evidence Ledger

**Last updated:** 2026-12-25 (UTC)  
**Scope:** One row per feature or material claim across MuseHub Android v3.7.0 and the five competitor products, strictly applying Evidence Rules 1–10.

## Evidence Classes
- **A — Artifact inspected:** APK ZIP, DEX strings, assets, bundled native libraries (from starter kit static pass; APK binary not re-inspected in this VM run).
- **B — Public source / metadata inspected:** GitHub REST API metadata, public README, public release notes retrieved 2026-12-25.
- **C — Inference:** Design implication or hypothesis requiring validation.
- **U — Unknown:** Not yet verified by static tooling or dynamic testing.

> **Rule reminder:** DEX strings (`A`) are **never** proof of runtime behavior. All dynamic tests are currently `NOT RUN` unless explicitly attached with device logs/screenshots.

---

## 1. MuseHub Android v3.7.0 — Artifact & Platform Claims

| ID | Feature / Claim | Source | Class | Confidence | Test Status | Unresolved Question / Caveat |
|---|---|---|---|---|---|---|
| MH-001 | Artifact size 9,812,173 bytes (9.36 MiB); SHA-256 `1b9532c8c26e56424b94837666a408a2101db5b81d75262240ea1ce96f51694f` | `audit/MUSEHUB_3.7.0_STATIC_AUDIT.md` + `andikachr/muse-hub-releases` `v3.7.0` release body | A + B | High | NOT RE-HASHED IN VM | APK binary not mounted in VM; SHA-256 cross-matches public release notes verbatim. |
| MH-002 | 276 ZIP entries; single primary `classes.dex` (1,358,076 bytes) | `audit/MUSEHUB_3.7.0_STATIC_AUDIT.md` | A | High | NOT RE-RUN | Need `dexdump` / `jadx` inventory to separate app-owned vs library classes. |
| MH-003 | Class namespace includes `id.gegevision.musehub` | `audit/MUSEHUB_3.7.0_STATIC_AUDIT.md` | A | Medium | NOT RUN | Does not prove `applicationId` in manifest; must decode binary `AndroidManifest.xml` with `aapt2`. |
| MH-004 | Exact `versionName`, `versionCode`, `minSdkVersion`, `targetSdkVersion`, permissions, exported components | Not yet decoded | U | Low | NOT RUN | Blocked until `MuseHub-Android-v3.7.0.apk` is supplied to `aapt2 dump badging/xmltree`. |
| MH-005 | APK signing cert switched from debug key to Gege Vision release key starting v3.6.0 | `andikachr/muse-hub-releases` README | B | Medium | NOT RUN | Unverified on `v3.7.0` binary; requires `apksigner verify --print-certs`. |
| MH-006 | MuseHub source code is **not** published publicly | `andikachr/muse-hub-releases` README + HTTP 404 `/license` | B | High | Verified (public repo) | Clean-room implementation mandatory for MUSE NEXUS. |
| MH-007 | Windows, Android, and Electron are distinct builds (Electron still at v3.4.7) | `andikachr/muse-hub-releases` README & `v3.7.0` release notes | B | High | Verified (metadata) | Never extrapolate Windows/Electron features to Android v3.7.0. |
| MH-008 | Native WireGuard libraries present for `arm64-v8a` and `x86_64` | `audit/MUSEHUB_3.7.0_STATIC_AUDIT.md` | A | High | NOT RUN | Check exact `.so` filenames, SONAME, stripped symbols, and license notices (`libwg-go.so` etc.) when APK is available. |
| MH-009 | Skill catalogue asset `assets/katalog-skill.json` has 213 entries across 8 categories; content under `assets/skill-isi/` and `assets/paket-skill/` | `audit/MUSEHUB_3.7.0_STATIC_AUDIT.md` | A | High | NOT RUN | Audit provenance, prompt-injection risk, external URLs, and license of bundled skill markdown files. |

## 2. MuseHub Android v3.7.0 — Core, Pro & Beta Feature Claims

| ID | Feature / Claim | Source | Class | Confidence | Test Status | Unresolved Question / Caveat |
|---|---|---|---|---|---|---|
| MH-010 | Account management: cards, session handling, sleep/wake, switching, local data | `audit/MUSEHUB_3.7.0_STATIC_AUDIT.md` | A | Medium | NOT RUN | Must verify WebView/cookie/storage cross-account isolation dynamically (`PRO-001`, sec suite). |
| MH-011 | **Account slots (CONFLICT):** Pro description & public README state Free 5 / Pro 15; another embedded DEX string states Free 3 slots | `audit/MUSEHUB_3.7.0_STATIC_AUDIT.md` + `andikachr/muse-hub-releases` README | A + B | Low (conflict) | NOT RUN (`PRO-001`) | **Do not silently resolve.** Test Free limit on fresh install and inspect what object type "Free 3" refers to (accounts vs presets vs schedules vs stale string). |
| MH-012 | License activation / revocation / offline grace period (1 license = 3 devices; local signature vs server revocation check) | `audit/MUSEHUB_3.7.0_STATIC_AUDIT.md` + `v3.7.0` release notes | A + B | Low (conflict) | NOT RUN (`PRO-002`–`004`, `PRO-026`) | Release notes admit real paid Pro auto-activation has not yet been tested end-to-end. Verify exact offline/revocation behavior on Android v3.7.0. |
| MH-013 | Broadcast (Pro): sequential send to multiple accounts; unlogged-in account reported as failure | `audit/MUSEHUB_3.7.0_STATIC_AUDIT.md` | A | Medium | NOT RUN (`PRO-005`, `006`, `024`) | Verify partial failure isolation, retry semantics, duplicate-send prevention on force-close. |
| MH-014 | Task Chain (Pro): previous reply passed to next step; long text may truncate; failures surfaced | `audit/MUSEHUB_3.7.0_STATIC_AUDIT.md` | A | Medium | NOT RUN (`PRO-007`–`009`, `025`) | Verify truncation disclosure, context integrity, step-2 failure halt/branch, durable state on process death. |
| MH-015 | Skill Transfer (Pro): sends install request with skill name/description; reply ≠ proof of install | `audit/MUSEHUB_3.7.0_STATIC_AUDIT.md` + `v3.7.0` notes | A + B | Medium | NOT RUN (`PRO-010`) | `v3.7.0` notes mention Free dialog now states skill was not sent; verify Pro transfer does not claim false install success. |
| MH-016 | Team Skills (213 catalogue; 5 free named skills; remainder Pro) + category `.md` packs | `audit/MUSEHUB_3.7.0_STATIC_AUDIT.md` | A | Medium | NOT RUN (`PRO-011`, `012`) | Verify pack completeness, path-traversal safety in filenames, provenance, and actual Free vs Pro gating. |
| MH-017 | API Key Vault: labelled provider keys, described as encrypted locally; adding new key is Pro; existing key reusable | `audit/MUSEHUB_3.7.0_STATIC_AUDIT.md` | A | Low (security unverified) | NOT RUN (`PRO-013`–`016`) | Static strings do **not** prove Android Keystore usage, cipher mode, IV handling, or backup exclusion. |
| MH-018 | Auto Approve (Pro, off by default): Android rules for Broadcast/Task Chain; skips app dialogs only, not Muse-side approvals | `audit/MUSEHUB_3.7.0_STATIC_AUDIT.md` | A | Medium | NOT RUN (`PRO-017`–`019`) | Confirm default OFF, strict rule scoping, and audit log completeness. |
| MH-019 | Analytics & Token Summary: local-device stats, 7-day activity; all-account token summary is Pro | `audit/MUSEHUB_3.7.0_STATIC_AUDIT.md` | A | Medium | NOT RUN (`PRO-020`, `021`) | Verify missing/stale values stay labelled `unknown`, not fabricated zeros or estimates. |
| MH-020 | Custom prompt presets (embedded strings suggest Pro effectively unlimited) | `audit/MUSEHUB_3.7.0_STATIC_AUDIT.md` | A | Low | NOT RUN (`PRO-022`) | Runtime check for exact Free cap and Pro behavior. |
| MH-021 | Content Stock capacity (strings mention Android Free 5 / Pro unlimited) | `audit/MUSEHUB_3.7.0_STATIC_AUDIT.md` | A | Low | NOT RUN (`PRO-023`) | Confirm whether Content Stock is actually exposed and Pro-gated in Android v3.7.0 UI. |
| MH-022 | Scheduled Send: Android due message enters Broadcast queue; user opens to continue sending (differs from Windows) | `audit/MUSEHUB_3.7.0_STATIC_AUDIT.md` | A | Medium | NOT RUN | Test exact-alarm permission, Doze mode, process death, timezone change, and notification wording truthfulness. |
| MH-023 | Decisions: cross-account permission inbox, explicitly described as NOT Pro-gated | `audit/MUSEHUB_3.7.0_STATIC_AUDIT.md` | A | Medium | NOT RUN | Verify allow-once/always/reject and behavior when target account is sleeping. |
| MH-024 | Other AIs (BETA): Gemini/GPT/Claude/DeepSeek via user API keys; web login does not join in-app chat or AI-to-AI mode | `audit/MUSEHUB_3.7.0_STATIC_AUDIT.md` | A | Medium | NOT RUN (`BETA-001`) | Verify per-provider API compatibility, streaming, cancellation, error surfaces, billing disclosure. |
| MH-025 | MCP Hub (BETA): external user-owned MCP endpoint; local key handling | `audit/MUSEHUB_3.7.0_STATIC_AUDIT.md` | A | Low | NOT RUN (`BETA-002`) | Verify transport (HTTP/SSE/stdio?), TLS, auth, per-tool grant, schema validation, secret redaction. |
| MH-026 | Pairing & Groups (BETA): pairing code/device token; does not transfer Muse login/session | `audit/MUSEHUB_3.7.0_STATIC_AUDIT.md` | A | Low | NOT RUN (`BETA-003`) | Verify entropy, expiry, replay resistance, revocation, wrong-device rejection, token storage. |
| MH-027 | VPN (BETA): user-supplied WireGuard config; app does not provide VPN server; IP check strings | `audit/MUSEHUB_3.7.0_STATIC_AUDIT.md` | A | Low | NOT RUN (`BETA-004`) | Public README notes real WireGuard provider config was not tested end-to-end on Windows; Android leak/kill-switch tests required. |
| MH-028 | Proxy: HTTP/HTTPS/SOCKS5; SOCKS5 auth only for app connections, NOT account WebView | `audit/MUSEHUB_3.7.0_STATIC_AUDIT.md` | A | Medium | NOT RUN | Verify fail-closed claim (Windows README claims fail-closed; Android unverified) and WebView proxy scope/leak. |
| MH-029 | Voice Notes (BETA): local voice note strings | `audit/MUSEHUB_3.7.0_STATIC_AUDIT.md` | A | Low | NOT RUN (`BETA-005`) | Verify `RECORD_AUDIO` permission UX, backgrounding, deletion, and storage limits. |
| MH-030 | Calls (BETA): strings describe local call room with **no audio path to Muse account** | `audit/MUSEHUB_3.7.0_STATIC_AUDIT.md` | A | Medium | NOT RUN (`BETA-006`) | Verify whether UI misrepresents this as a live Muse voice call. |
| MH-031 | Export/import: excludes account sessions, passwords, licenses, API keys, schedules, task chains | `audit/MUSEHUB_3.7.0_STATIC_AUDIT.md` | A | Medium | NOT RUN (`PRO-016`, `027`) | Inspect real exported ZIP/JSON archive contents for secret leakage and import schema validation. |
| MH-032 | Android large video download saves to gallery; image revision displays after reload | `andikachr/muse-hub-releases` `v3.7.0` notes | B | Low | NOT RUN | Release-note claim only; not yet dynamically tested. |
| MH-033 | Cross-device encrypted session export/import ("Pindah Sesi") | `andikachr/muse-hub-releases` README | B | Low | NOT RUN | README claim (written around v3.6.0); verify whether present in Android v3.7.0 and audit password KDF / encryption. |

## 3. Competitor Artifact & Provenance Claims

| ID | Product / Claim | Source | Class | Confidence | Test Status | Unresolved Question / Caveat |
|---|---|---|---|---|---|---|
| CP-001 | Muse Switcher 1.9.7 APK SHA-256 `08e75506...2945b5`; repo MIT (`a6bd6b67...`), no root `NOTICE` | `audit/COMPETITOR_EVIDENCE_REGISTER.md` + GitHub API | A (prior) + B | Medium | NOT RE-HASHED | `v1.9.7` GitHub release does not publish a `.sha256` file for Android APK; verify APK-to-commit correspondence before any reuse. |
| CP-002 | Muse Workspace beta APK SHA-256 `93247196...8498c8`; repo MIT (`95c8c632...`); Android tagged `android-v0.1.0-beta11` separately from desktop `v0.7.0` | `audit/COMPETITOR_EVIDENCE_REGISTER.md` + GitHub API | A (prior) + B | Medium | NOT RE-HASHED | Android beta asset includes `Apache-2.0.txt` (likely dependency/license notice); confirm which beta tag matches `93247196...`. |
| CP-003 | MuseDeck 0.3.7 APK SHA-256 `c8f26fbe...2f8bb`; repo MIT; `v0.3.7` tag `8e1a8b14...` vs `v0.4.0` tag `2c229da5...` | `audit/COMPETITOR_EVIDENCE_REGISTER.md` + GitHub API | A (prior) + B | Medium | NOT RE-HASHED | **Rule 5:** Distinguish inspected `0.3.7` APK from supplied `0.4.0` release notes. Verify `SHA256SUMS.txt` on both tags. |
| CP-004 | Multi.Agent 0.5.0 APK SHA-256 `4620f9d3...071d0`; repo GitHub API now reports **`Apache-2.0`** (`840e09c8...`); latest release `v0.9.14` | `audit/COMPETITOR_EVIDENCE_REGISTER.md` + GitHub API | A (prior) + B | Medium | NOT RE-HASHED | Starter kit said `LICENSE not retrieved`. Do **not** copy code until full `LICENSE`, transitive deps, and exact commit for `0.5.0` vs `v0.9.14` are audited. |
| CP-005 | Musenatix Free 1.1.3 APK SHA-256 `5aa6971c...8531a0`; repo has **NO LICENSE** (`24aa59a3...`); latest release `v1.1.4` | `audit/COMPETITOR_EVIDENCE_REGISTER.md` + GitHub API | A (prior) + B | High | NOT RE-HASHED | **Strict NO-COPY.** No license grant exists. |
| CP-006 | MuseHub Android vs competitor cross-product blind spots (unified capability registry, traceable errors, dissent-preserving multi-agent, resource scheduler, least-privilege tools, backup key recovery) | `audit/COMPETITOR_EVIDENCE_REGISTER.md` | C | Medium | N/A (design) | Validate each blind spot against MUSE NEXUS architecture & PoC tests. |

## 4. Architecture & Environment Claims (MUSE NEXUS)

| ID | Claim | Source | Class | Confidence | Test Status | Unresolved Question / Caveat |
|---|---|---|---|---|---|---|
| MN-001 | Local VM contains Android SDK build-tools `33.0.2`, `34.0.0`, `35.0.0` (`aapt`, `aapt2`, `apksigner`, `dexdump`, `zipalign`), `adb` `37.0.1`, `gradle` `8.8`, `java` `21.0.13` | Direct command inspection in VM (2026-12-25) | A (env) | High | Verified | `jadx`, `apktool`, `baksmali`, `smali` not installed; emulator/physical device availability not checked. |
| MN-002 | `teddytohari/muse-nexus` is currently `PUBLIC` | `gh repo view` (2026-12-25) | B | High | Verified | Conflicts with `MOBILE_WORKFLOW.md` private-repo recommendation; owner decision needed. |
| MN-003 | Minimum Android version and target device memory budget | `project/DECISIONS.md` | U | Low | NOT DECIDED | Open decision #1 — blocks resource test thresholds & WebView multi-profile design. |
| MN-004 | Two initial MVP providers with lawful, stable API/OAuth paths | `project/DECISIONS.md` | U | Low | NOT DECIDED | Open decision #2 — tracked in `docs/product/PROVIDER_SHORTLIST.md`. |
