# MUSE NEXUS Stage 1 — Gap Report & Smallest Next Experiment

**Date:** 2026-12-25 (UTC)  
**Branch:** `stage1/reverse-engineering-audit`  
**Overall Stage 1 Status:** **IN PROGRESS (Documentation & static metadata pass complete; binary & dynamic evidence blocked)**

---

## 1. Exit Criteria Status (`project/STAGE1_EXIT_CRITERIA.md`)

| # | Exit Criterion | Status | Evidence / Gap |
|---|---|---|---|
| 1 | MuseHub 3.7.0 static audit completed with decoded manifest, DEX inventory, signing metadata and dependency/native library inventory | **DONE (Static pass verified)** | Completed in `S1-E1` on 2026-12-25 UTC — see [MUSEHUB_3.7.0_S1E1_BINARY_AUDIT.md](MUSEHUB_3.7.0_S1E1_BINARY_AUDIT.md). Optional `jadx` method-level flow review remains useful for `window.HubBridge`, Vault crypto params, and self-updater SHA-256 check. |
| 2 | Dynamic Pro test matrix executed or each blocked test has a documented reason and owner | **PARTIAL (Documented, NOT RUN)** | Expanded matrix ready ([PRO_FEATURE_TEST_MATRIX_EXPANDED.md](../testing/PRO_FEATURE_TEST_MATRIX_EXPANDED.md)). All 28 Pro + 4 supplementary tests `NOT RUN` (blocked on device/emulator, test accounts, and test license). Owner assignment needed. |
| 3 | Beta matrix executed sufficiently to classify each beta as ready, limited, broken or not testable | **PARTIAL (Documented, NOT RUN)** | Expanded matrix ready ([BETA_FEATURE_TEST_MATRIX_EXPANDED.md](../testing/BETA_FEATURE_TEST_MATRIX_EXPANDED.md)). All 6 beta suites `NOT RUN` (pending device + test MCP/WG/API endpoints). |
| 4 | Competitor matrix covers all six products and separates APK evidence from release notes/public README claims | **DONE (Ready for review)** | [COMPETITOR_FEATURE_MATRIX.md](../product/COMPETITOR_FEATURE_MATRIX.md) covers all 6 apps with `A` / `B` / `U` separation and strict platform/version boundaries. |
| 5 | Candidate source reuse decisions include exact commit/tag, license, notices and dependency checks | **PARTIAL** | Public HEAD commits, SPDX licenses (incl. `Apache-2.0` on `Multi.Agent`), root `NOTICE` absence, and release tags verified on 2026-12-25. APK-to-commit matching and transitive dependency/SBOM audits are **NOT RUN**. All reuse gates remain `BLOCKED`/`PROHIBITED`. |
| 6 | Provider shortlist has official API/auth/terms evidence and two testable MVP candidates | **GAP** | Evaluation template created ([PROVIDER_SHORTLIST.md](../product/PROVIDER_SHORTLIST.md)). Official vendor ToS, pricing, quotas, streaming/tool specs, and test-key access have **not** been verified yet (`U`). |
| 7 | Account/session isolation threat model reviewed | **PARTIAL (Drafted, needs owner review)** | [STAGE1_THREAT_MODEL.md](../security/STAGE1_THREAT_MODEL.md) covers `TM-01`–`TM-15`. Note new `S1-E1` findings (`window.HubBridge`, `REQUEST_INSTALL_PACKAGES`, Cloudflare Workers telemetry, 15 `:akun_slot*` processes). Pending product owner review. |
| 8 | API key/credential storage and export/restore data flow documented | **PARTIAL** | `allowBackup=false`, `usesCleartextTraffic=false`, and Keystore/AES-GCM/PBKDF2 DEX strings verified statically; formal data-flow diagram + dynamic/code-flow verification (`PRO-013`–`016`, `027`) still pending. |
| 9 | Domain entities and provider adapter contract reviewed | **GAP** | Capability registry preview added in `PROVIDER_SHORTLIST.md`; full `core-domain` entity & state-machine spec not yet written (intentionally deferred until exit criteria #2–#6 clarify constraints). |
| 10 | Android PoC plan covers local DB, vault and one adapter; no claim of implementation until built/tested | **GAP** | Not drafted yet; depends on Open Decisions #1, #2, #5 and exit criteria review. |
| 11 | Resource test plan targets a constrained Android device and bounds WebViews/parallel agents | **PARTIAL** | Track 4 defined in [STAGE1_TEST_PLAN.md](../testing/STAGE1_TEST_PLAN.md). `S1-E1` proved MuseHub runs up to **15 separate `:akun_slot*` processes**, making RAM budgeting critical. Missing concrete target device spec (Open Decision #1). |
| 12 | Release gates are measurable and all unknowns are explicitly listed | **DONE (Ready for review)** | Measurable gates in expanded test matrices & test plan; all unknowns tracked in [EVIDENCE_LEDGER.md](EVIDENCE_LEDGER.md). |

---

## 2. Priority Unknowns & Blockers

1. **No test device / emulator / dummy accounts / test API keys (`BLOCKER`):** Blocks all dynamic Pro (`PRO-001`–`028`), supplementary (`SUP-001`–`004`), Beta (`BETA-001`–`006`), security, and resource tests.
2. **Method-level control flow not inspected (`PARTIAL GAP`):** `jadx` is not installed in VM; Keystore parameters, `window.HubBridge` exposed methods, self-updater SHA-256 enforcement (`REQUEST_INSTALL_PACKAGES`), and exact telemetry payloads to `musehub-feedback.gegemail.workers.dev` remain unverified beyond string/manifest inspection.
3. **Free slot conflict (3 vs 5) — `OPEN` (`MH-011`):** `S1-E1` found active enforcement strings say **Free 5 / Pro 15**, `"Free plan (3 slots)"` sits next to legacy local-key copy, and `"Free: up to 3 ("` refers to Preset Prompts. Still **NOT closed** until `PRO-001` runs on device.
4. **License / offline / revocation conflict — `OPEN` (`MH-012`):** DEX contains both legacy local-key copy and live Cloudflare Worker license endpoints (`/v1/licenses/{activate,cek,claim,revoked}`) + `SHA256withECDSA` + `DICABUT_TTL_MS`. Requires `PRO-002`–`004` & `PRO-026`.
5. **Extra uncatalogued skill & supply-chain surface (`MH-038`):** `assets/skill-isi/remotion.md` is bundled outside `katalog-skill.json` (214 vs 213); 72/214 contain URLs and 42/214 contain shell/script keywords.
6. **Repository visibility mismatch:** `teddytohari/muse-nexus` is currently `PUBLIC`, contrary to `MOBILE_WORKFLOW.md` recommendation (`private`).
7. **Provider selection unverified (`Open Decision #2`):** Need official docs/ToS/quota verification for 2 MVP API providers.
8. **Target device spec undefined (`Open Decision #1`):** Minimum Android API level and RAM budget not yet ratified.

---

## 3. Smallest Next Experiment (Recommended)

**Experiment S1-E2 (No Device Required) — Verify Official API Docs & ToS for 2–3 MVP Provider Candidates**
- **Why smallest & highest value now:** Closes **Exit Criterion #6** without needing hardware or test accounts. Verify live official documentation, BYOK Android ToS, streaming/tool calling, usage telemetry, rate-limit headers, and current pricing links for **Google Gemini API**, **OpenAI API**, and **Anthropic Messages API** to fill `docs/product/PROVIDER_SHORTLIST.md` evaluation cards.
- **Alternative (if test device/emulator is available via Remote Control):** Run **P0 Dynamic Smoke Test (`PRO-001` + `SUP-001` + `PRO-017`)** on `MuseHub-Android-v3.7.0.apk` to definitively close the Free 3 vs 5 slot question, verify 15-process WebView isolation & RAM footprint, and confirm Auto Approve default OFF.
