# MUSE NEXUS Stage 1 — Gap Report & Smallest Next Experiment

**Date:** 2026-12-25 (UTC)  
**Branch:** `stage1/reverse-engineering-audit`  
**Overall Stage 1 Status:** **IN PROGRESS (Documentation & static metadata pass complete; binary & dynamic evidence blocked)**

---

## 1. Exit Criteria Status (`project/STAGE1_EXIT_CRITERIA.md`)

| # | Exit Criterion | Status | Evidence / Gap |
|---|---|---|---|
| 1 | MuseHub 3.7.0 static audit completed with decoded manifest, DEX inventory, signing metadata and dependency/native library inventory | **GAP / BLOCKED** | Plan & preinstalled SDK tools documented in [APK_TOOLING_PLAN.md](APK_TOOLING_PLAN.md). `MuseHub-Android-v3.7.0.apk` is **not** attached in this VM, so manifest, signing cert, DEX inventory, and `.so` metadata are `NOT RUN`. |
| 2 | Dynamic Pro test matrix executed or each blocked test has a documented reason and owner | **PARTIAL (Documented, NOT RUN)** | Expanded matrix ready ([PRO_FEATURE_TEST_MATRIX_EXPANDED.md](../testing/PRO_FEATURE_TEST_MATRIX_EXPANDED.md)). All 28 Pro + 4 supplementary tests `NOT RUN` (blocked on APK, device, test accounts/license). Owner assignment needed. |
| 3 | Beta matrix executed sufficiently to classify each beta as ready, limited, broken or not testable | **PARTIAL (Documented, NOT RUN)** | Expanded matrix ready ([BETA_FEATURE_TEST_MATRIX_EXPANDED.md](../testing/BETA_FEATURE_TEST_MATRIX_EXPANDED.md)). All 6 beta suites `NOT RUN` (pending APK + device + test MCP/WG/API endpoints). |
| 4 | Competitor matrix covers all six products and separates APK evidence from release notes/public README claims | **DONE (Ready for review)** | [COMPETITOR_FEATURE_MATRIX.md](../product/COMPETITOR_FEATURE_MATRIX.md) covers all 6 apps with `A` / `B` / `U` separation and strict platform/version boundaries. |
| 5 | Candidate source reuse decisions include exact commit/tag, license, notices and dependency checks | **PARTIAL** | Public HEAD commits, SPDX licenses (including newly observed `Apache-2.0` on `Multi.Agent`!), root `NOTICE` absence, and release tags verified on 2026-12-25. APK-to-commit matching and transitive dependency/SBOM audits are **NOT RUN**. All reuse gates remain `BLOCKED`/`PROHIBITED`. |
| 6 | Provider shortlist has official API/auth/terms evidence and two testable MVP candidates | **GAP** | Evaluation template created ([PROVIDER_SHORTLIST.md](../product/PROVIDER_SHORTLIST.md)). Official vendor ToS, pricing, quotas, streaming/tool specs, and test-key access have **not** been verified yet (`U`). |
| 7 | Account/session isolation threat model reviewed | **PARTIAL (Drafted, needs owner review)** | [STAGE1_THREAT_MODEL.md](../security/STAGE1_THREAT_MODEL.md) covers `TM-01`–`TM-15`. Pending product owner review & Open Decision #3/#4. |
| 8 | API key/credential storage and export/restore data flow documented | **PARTIAL** | Threat model controls defined (`TM-02`, `TM-03`, `TM-09`, `TM-11`). Formal data-flow diagram + MuseHub binary verification (`allowBackup`, Keystore usage, export archive contents) still pending. |
| 9 | Domain entities and provider adapter contract reviewed | **GAP** | Capability registry preview added in `PROVIDER_SHORTLIST.md`; full `core-domain` entity & state-machine spec not yet written (intentionally deferred until exit criteria #1–#6 clarify constraints). |
| 10 | Android PoC plan covers local DB, vault and one adapter; no claim of implementation until built/tested | **GAP** | Not drafted yet; depends on Open Decisions #1, #2, #5 and exit criteria review. |
| 11 | Resource test plan targets a constrained Android device and bounds WebViews/parallel agents | **PARTIAL** | Track 4 defined in [STAGE1_TEST_PLAN.md](../testing/STAGE1_TEST_PLAN.md). Missing concrete target device spec (Open Decision #1: minSdk & RAM budget). |
| 12 | Release gates are measurable and all unknowns are explicitly listed | **DONE (Ready for review)** | Measurable gates in expanded test matrices & test plan; all unknowns tracked in [EVIDENCE_LEDGER.md](EVIDENCE_LEDGER.md). |

---

## 2. Priority Unknowns & Blockers

1. **Missing APK binary in VM (`BLOCKER`):** `MuseHub-Android-v3.7.0.apk` (`1b9532c8...51694f`) is not present in workspace/upload, blocking `aapt2`/`apksigner`/`dexdump` verification of manifest, SDK levels, permissions, `allowBackup`, signing cert, native `.so` files, and `katalog-skill.json`.
2. **No test device / emulator / test accounts / test API keys (`BLOCKER`):** Blocks all dynamic Pro, Beta, security, and resource tests.
3. **Free slot conflict (3 vs 5) — `UNRESOLVED`:** Embedded string conflict (`MH-011`) must be checked in decoded string resources AND dynamically via `PRO-001`.
4. **License / offline / revocation conflict — `UNRESOLVED`:** Local-signature vs periodic server revocation + grace period (`MH-012`), plus release notes admit first paid Pro auto-activation has not been tested end-to-end.
5. **Repository visibility mismatch:** `teddytohari/muse-nexus` is currently `PUBLIC`, contrary to `MOBILE_WORKFLOW.md` recommendation (`private`).
6. **Provider selection unverified (`Open Decision #2`):** Need live official docs check & test-key access for 2 MVP API providers (e.g., Gemini API, OpenAI API, Anthropic API, DeepSeek API).
7. **Target device spec undefined (`Open Decision #1`):** Minimum Android API level and RAM budget not yet ratified.
8. **Multi.Agent license change needs full text review:** GitHub now reports `Apache-2.0` (starter kit said license not retrieved); still do **not** copy code until full audit & commit mapping.

---

## 3. Smallest Next Experiment (Recommended)

**Experiment S1-E1 — Single-Pass Static Decode of `MuseHub-Android-v3.7.0.apk` (No Device Needed, ~5 Minutes)**
- **Why smallest & highest value:** Unlocks Exit Criterion #1 immediately inside this VM (which already has `aapt2` 2.19, `apksigner` 0.9, `dexdump`, `sha256sum`, `python3`), resolves `MH-003`/`MH-004`/`MH-005`/`MH-008`/`MH-009`, verifies `allowBackup`/`usesCleartextTraffic`/permissions/exported components, and may immediately disambiguate the **Free 3 vs 5** string resource (`MH-011`) — **without** needing an Android device, test accounts, or API keys yet.
- **Input needed from product owner:** Attach `MuseHub-Android-v3.7.0.apk` (verify SHA-256 `1b9532c8c26e56424b94837666a408a2101db5b81d75262240ea1ce96f51694f`) OR confirm if you prefer fetching only read-only metadata without inspecting the binary here.
- **Success output:** Sanitized manifest/permissions/signing/DEX-prefix/native-lib summary added to `docs/audit/EVIDENCE_LEDGER.md` (zero APK binaries or proprietary source committed to GitHub).

**Parallel zero-blocker follow-up (if desired next):**
- Verify official API docs/ToS for two candidate providers (e.g., **Google Gemini API** + **OpenAI API** or **Anthropic API**) to fill `docs/product/PROVIDER_SHORTLIST.md` evaluation cards (`Exit Criterion #6`).
