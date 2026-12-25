# MUSE NEXUS Stage 1 — Gap Report & Smallest Next Experiment

**Date:** 2026-12-25 (UTC)  
**Branch:** `stage1/reverse-engineering-audit`  
**Overall Stage 1 Status:** **IN PROGRESS (Documentation & static metadata pass complete; binary & dynamic evidence blocked)**

---

## 1. Exit Criteria Status (`project/STAGE1_EXIT_CRITERIA.md`)

| # | Exit Criterion | Status | Evidence / Gap |
|---|---|---|---|
| 1 | MuseHub 3.7.0 static audit completed with decoded manifest, DEX inventory, signing metadata and dependency/native library inventory | **DONE (Static + JADX + bytecode verified)** | Completed in `S1-E1` ([MUSEHUB_3.7.0_S1E1_BINARY_AUDIT.md](MUSEHUB_3.7.0_S1E1_BINARY_AUDIT.md)) + `S1-E2` ([S1E2_DEX_DECOMPILATION_REPORT.md](S1E2_DEX_DECOMPILATION_REPORT.md), [PRO_FEATURE_IMPLEMENTATION_MAP.md](PRO_FEATURE_IMPLEMENTATION_MAP.md)). |
| 2 | Dynamic Pro test matrix executed or each blocked test has a documented reason and owner | **PARTIAL (Documented, NOT RUN)** | Expanded matrix ready ([PRO_FEATURE_TEST_MATRIX_EXPANDED.md](../testing/PRO_FEATURE_TEST_MATRIX_EXPANDED.md)). All 28 Pro + 4 supplementary tests `NOT RUN` (blocked on device/emulator, dummy accounts, test license). Owner assignment needed. |
| 3 | Beta matrix executed sufficiently to classify each beta as ready, limited, broken or not testable | **PARTIAL (Static classified; dynamic NOT RUN)** | Static code classifications complete ([BETA_IMPLEMENTATION_AUDIT.md](BETA_IMPLEMENTATION_AUDIT.md)): AI Lain `IMPLEMENTED` (non-streaming), MCP Hub `PARTIALLY IMPLEMENTED` (custom REST, not MCP JSON-RPC), Pairing `IMPLEMENTED`, VPN `IMPLEMENTED`, Voice Notes `IMPLEMENTED` (local), Calls `PLACEHOLDER`/`UI ONLY`. Dynamic tests `BETA-001`–`006` remain `NOT RUN`. |
| 4 | Competitor matrix covers all six products and separates APK evidence from release notes/public README claims | **DONE (Ready for review)** | [COMPETITOR_FEATURE_MATRIX.md](../product/COMPETITOR_FEATURE_MATRIX.md) covers all 6 apps with `A` / `B` / `U` separation. |
| 5 | Candidate source reuse decisions include exact commit/tag, license, notices and dependency checks | **PARTIAL** | Public HEAD commits, SPDX licenses (incl. `Apache-2.0` on `Multi.Agent`), root `NOTICE` absence, and release tags verified on 2026-12-25. APK-to-commit matching and SBOM/dependency audits `NOT RUN`. All reuse gates stay `BLOCKED`/`PROHIBITED`. |
| 6 | Provider shortlist has official API/auth/terms evidence and two testable MVP candidates | **GAP** | Evaluation template ready ([PROVIDER_SHORTLIST.md](../product/PROVIDER_SHORTLIST.md)); official vendor ToS, quotas, streaming/tool specs, pricing links, and test keys still `U`. |
| 7 | Account/session isolation threat model reviewed | **PARTIAL (Deep-audited; needs owner review)** | [STAGE1_THREAT_MODEL.md](../security/STAGE1_THREAT_MODEL.md) + S1-E2 [ACCOUNT_ISOLATION_AUDIT.md](../security/ACCOUNT_ISOLATION_AUDIT.md) + [WEBVIEW_BRIDGE_SECURITY_AUDIT.md](../security/WEBVIEW_BRIDGE_SECURITY_AUDIT.md). Pending owner review & Open Decisions #3/#4. |
| 8 | API key/credential storage and export/restore data flow documented | **DONE (Static code verified; dynamic pending)** | [KEY_VAULT_IMPLEMENTATION_AUDIT.md](../security/KEY_VAULT_IMPLEMENTATION_AUDIT.md) maps Keystore AES-256-GCM (`BankApiKey`, `KunciAman`, `VpnProxyActivity`), `PindahSesi` PBKDF2 210k + AAD, plaintext `preferensi.json` & `bridge-token.txt`, and `EksporImporKonfig` strict allowlist. Dynamic `PRO-013`–`016`, `027` still `NOT RUN`. |
| 9 | Domain entities and provider adapter contract reviewed | **GAP** | Capability registry preview in `PROVIDER_SHORTLIST.md`; full `core-domain` spec deferred until exit criteria #6 & Open Decisions #1–#5 reviewed. |
| 10 | Android PoC plan covers local DB, vault and one adapter; no claim of implementation until built/tested | **GAP** | Deferred until product owner reviews Stage 1 findings. |
| 11 | Resource test plan targets a constrained Android device and bounds WebViews/parallel agents | **PARTIAL** | Track 4 updated in [STAGE1_TEST_PLAN.md](../testing/STAGE1_TEST_PLAN.md); `S1-E2` confirmed 15 separate `:akun_slotN` processes each with `app_webview_akun-slotN`. Missing ratified device RAM/minSdk spec (Open Decision #1). |
| 12 | Release gates are measurable and all unknowns are explicitly listed | **DONE (Ready for review)** | Measurable gates in expanded test matrices & test plan; all unknowns tracked in [EVIDENCE_LEDGER.md](EVIDENCE_LEDGER.md). |

---

## 2. Priority Unknowns & Findings After S1-E2 / S1-E3 Planning

1. **Actual runtime constraints (`ENVIRONMENT`):** Single Android phone with MuseHub `v3.7.0` installed; **no PC, no `adb`, no emulator**. All runtime evidence must come from manual phone checks + redacted screenshots/recordings (no `logcat` required).
2. **HIGH static security findings in MuseHub v3.7.0 (informing MUSE NEXUS clean-room design):**
   - `window.HubBridge` (`AccountRuntime.JembatanKuota`) has **no origin check** and is injected into **both main and popup WebViews** (`onKuota` writes caller-supplied `tangkapan.teks` to `Diagnostik` logs & triggers fake notifications).
   - `Pairing.tokenBridge()` stores relay device token in **plaintext** `filesDir/bridge-token.txt` (`MH-040`).
   - `Preferensi` stores license key & revocation/device state in **plaintext, non-atomic** `preferensi.json`.
   - `McpHub` is a custom REST dashboard (not standard MCP JSON-RPC), with unbounded response reading and no per-tool permission grant.
3. **Unresolved dynamic questions (`NOT RUN` — `0 / 50` executed in `S1-E3`):**
   - `PRO-001` (`MH-011`): Code confirms **Free 5 / Pro 15** — confirm dynamically on phone.
   - `PRO-002`–`004` (`MH-012`): Offline has **no expiry timer** in `Preferensi.lisensi()` — confirm live if Pro license available.
   - `SUP-004` / `BETA-004`: Verify proxy fail-closed & WireGuard leak/kill-switch (full tests need own server/config).
   - `BETA-003` / `PRO-026` / `SEC-003`: Require 2nd phone (`2-HP`), 3–4 devices (`Multi-Device`), or controlled test HTML host (`Lab/PC`).
   - `Pembaruan.java` (`MH-034`): Deep audit of `REQUEST_INSTALL_PACKAGES` SHA-256 verification not yet inspected.
4. **Repository visibility mismatch:** `teddytohari/muse-nexus` is currently `PUBLIC`, contrary to `MOBILE_WORKFLOW.md` (`private`).
5. **Provider selection unverified (`Open Decision #2`):** Official docs/ToS/quota check for 2 MVP API providers still pending.

---

## 3. Smallest Next Experiment (Adapted for Single Android Phone)

**Experiment `S1-E3` Wave 1 — Safe Zero-Cost Mobile Baseline (~10 Minutes, 1 HP Only, No License/Key/ADB)**
- Follow [S1E3_MOBILE_TEST_GUIDE.md](../testing/S1E3_MOBILE_TEST_GUIDE.md) and [S1E3_MOBILE_TEST_MATRIX.md](../testing/S1E3_MOBILE_TEST_MATRIX.md):
  1. `BASE-001`, `BASE-002`, `BASE-003` (version, permissions, offline start, device specs)
  2. `PRO-017` (confirm Auto Approve defaults OFF)
  3. `SUP-003` (Decisions Inbox on Free tier)
  4. `BETA-006` (Calls local placeholder truthfulness)
  5. `PRO-020`, `PRO-022`, `PRO-023` (Analytics, Preset Prompt Free cap, Content Stock exposure)
- Send redacted screenshots & Actual Results template to **ChatGPT** for analysis, then paste the curated batch back to **Antigravity** to update [S1E3_EVIDENCE_REGISTER.md](../testing/S1E3_EVIDENCE_REGISTER.md) and [S1E3_RUNTIME_TEST_REPORT.md](../testing/S1E3_RUNTIME_TEST_REPORT.md).
- *Parallel zero-device option:* Complete official API docs/ToS evaluation cards in [PROVIDER_SHORTLIST.md](../product/PROVIDER_SHORTLIST.md) (`Exit Criterion #6`).
