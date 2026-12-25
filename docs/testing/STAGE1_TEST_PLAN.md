# MUSE NEXUS Stage 1 — Comprehensive Test Plan

**Date:** 2026-12-25 (UTC)  
**Status:** Test plan defined; **no dynamic, security, resource, or regression tests have been executed yet (`NOT RUN`).**  
**Related matrices:**
- [PRO_FEATURE_TEST_MATRIX_EXPANDED.md](../testing/PRO_FEATURE_TEST_MATRIX_EXPANDED.md) (`PRO-001`–`PRO-028`, `SUP-001`–`SUP-004`)
- [BETA_FEATURE_TEST_MATRIX_EXPANDED.md](../testing/BETA_FEATURE_TEST_MATRIX_EXPANDED.md) (`BETA-001`–`BETA-006`)
- [APK_TOOLING_PLAN.md](../audit/APK_TOOLING_PLAN.md)
- [STAGE1_THREAT_MODEL.md](../security/STAGE1_THREAT_MODEL.md)

---

## 1. Five Testing Tracks

### Track 1 — Static & Supply-Chain Audit
- **Target:** `MuseHub-Android-v3.7.0.apk` (when supplied) + competitor candidate repos before any reuse.
- **Scope:**
  - Verify SHA-256 integrity (`1b9532c8...51694f`).
  - Decode `AndroidManifest.xml`, `resources.arsc`, `network_security_config.xml`, permissions, `allowBackup`/`dataExtractionRules`, exported components (`aapt2`).
  - Verify APK signature schemes & cert digest (`apksigner`).
  - Inventory `classes.dex` package prefixes (`dexdump`) and native `.so` libraries + hashes.
  - Audit `assets/katalog-skill.json` (213 entries) for structure, external URLs, and prompt-injection/script risks.
  - Check license/NOTICE/SBOM/commit-to-APK correspondence for any MIT/Apache-2.0 candidate repo before reuse.
- **Pass gate:** Zero unverified manifest/SDK/permission guesses remaining in `EVIDENCE_LEDGER.md`.
- **Current status:** **NOT RUN** (APK not present in VM). Public repo metadata check completed (Class B).

### Track 2 — Dynamic Functional Audit (Pro, Beta, Core)
- **Target:** Clean dedicated test device/emulator running `MuseHub-Android-v3.7.0.apk` with authorized dummy accounts and disposable low-cap API keys.
- **Scope:**
  - Execute `PRO-001`–`PRO-028` (focus first on P0: `PRO-001` Free 3 vs 5 conflict, `PRO-002`–`004` license/offline, `PRO-005`–`010` Broadcast/Task Chain/Skill Transfer).
  - Execute `BETA-001`–`BETA-006` and assign each beta outcome (`READY` / `LIMITED` / `BROKEN` / `NOT TESTABLE`).
  - Execute `SUP-001`–`SUP-004` (isolation, scheduled send queue, non-Pro decisions, proxy scope/fail-closed).
- **Pass gate:** Every test recorded with `apk_sha256`, device/Android/WebView version, exact steps, actual result, sanitized screenshots/logs, and status (`PASS`/`FAIL`/`BLOCKED`/`N/A`).
- **Current status:** **NOT RUN**.

### Track 3 — Security & Privacy Track
- **Target:** Threats `TM-01`–`TM-15` in [STAGE1_THREAT_MODEL.md](../security/STAGE1_THREAT_MODEL.md).
- **Scope:**
  - **Account Isolation:** Verify zero cookie/localStorage/IndexedDB bleed between Accounts A & B (`SUP-001`).
  - **Secret Redaction:** Grep sanitized `logcat`, crash text, UI errors, and exported settings archive for disposable API keys, pairing tokens, and license keys (`PRO-013`, `016`, `BETA-001`–`003`).
  - **Network Fail-Closed:** Broken HTTP/SOCKS5 proxy must block account load; test IPv4/IPv6/DNS leaks on WireGuard drop (`BETA-004`, `SUP-004`); verify TLS rejection on invalid cert (`BETA-002`).
  - **Supply-Chain & Prompt Injection:** Benign marker prompt-injection fixture inside test skill `.md` / Step 1 chain output must NOT trigger tool execution or leak Vault key.
  - **Auto Approve Scope:** Confirm default OFF and zero bypass of Muse-side permissions (`PRO-017`–`019`).
  - **Import Safety:** Test malformed JSON and Zip Slip test archive against Settings Import (`PRO-027`).
- **Pass gate:** Zero unresolved S0 findings before moving any pattern into MUSE NEXUS MVP.
- **Current status:** **NOT RUN**.

### Track 4 — Constrained-Device Resource & Reliability Track
- **Target:** Representative constrained Android device (specify exact RAM/SoC once Open Decision #1 is ratified — e.g., 4 GB RAM, Android 10–14).
- **Measurements (via `adb shell dumpsys meminfo`, `batterystats`, `gfxinfo`):**
  - Baseline idle PSS RAM & cold-start time.
  - Active PSS RAM scaling at 1, 3, 5 (and 10/15 if Pro) accounts.
  - Memory reclaimed after Sleep mode / WebView teardown.
  - Background behavior, Doze alarm accuracy (`SUP-002`), process death mid-Broadcast (`PRO-024`) and mid-Task Chain (`PRO-025`).
  - Thermal/frame-jank observations during 10-minute multi-account active run (`PRO-028`).
- **Pass gate:** Measurable RAM/concurrency budget established to inform MUSE NEXUS scheduler limits.
- **Current status:** **NOT RUN**.

### Track 5 — Regression & Conformance Track (For Future MUSE NEXUS PoC)
- **Target:** MUSE NEXUS future `core-domain` + `provider-adapters` + `app-android` (NOT scaffolded in Stage 1).
- **Planned automated suites (once Stage 1 exits):**
  - Domain unit tests: task state machine transitions, idempotency keys, retry/halt rules, provenance tags, allowlist export serializer.
  - Provider adapter contract tests: streaming SSE, cancellation, error taxonomy (401/403/429/5xx), tool schema validation, honest `usage`/`quota` nullability.
  - Security regression tests: redaction interceptor, Zip Slip rejection, Keystore wrapper instrumentation test, default-OFF auto-approve.
  - Evidence gate: CI must fail on plaintext secret patterns and unverified status transitions.
- **Current status:** **NOT STARTED** (blocked on Stage 1 exit approval).

---

## 2. Test Environment Requirements & Data Handling

| Requirement | Detail |
|---|---|
| Test device | Dedicated phone or emulator (never tester's personal primary account device) |
| Accounts | Authorized dummy test accounts only |
| API keys | Disposable keys with strict low spend cap; revoke immediately after Stage 1 run |
| Log hygiene | Strip `Authorization`, cookies, emails, API keys, pairing tokens, license keys before saving/attaching |
| Evidence storage | Keep screenshots/logs containing account identifiers **out of public GitHub** |

---

## 3. Execution Summary

| Track | Total Planned Items | Executed | Passed | Failed | Blocked / Not Run |
|---|---:|---:|---:|---:|---:|
| Track 1 — Static & Supply Chain | 6 APK steps + 6 repo metadata checks | 1 (public GitHub metadata only) | 0 APK steps | 0 | 6 APK steps (`BLOCKED`: APK missing) |
| Track 2 — Dynamic Functional | 38 (`PRO-001`–`028`, `BETA-001`–`006`, `SUP-001`–`004`) | 0 | 0 | 0 | 38 (`NOT RUN`) |
| Track 3 — Security & Privacy | 15 threat areas (`TM-01`–`TM-15`) | 0 | 0 | 0 | 15 (`NOT RUN`) |
| Track 4 — Resource & Reliability | 1 constrained-device profile (`PRO-028` + recovery) | 0 | 0 | 0 | All (`NOT RUN`) |
| Track 5 — Regression & Conformance | Future MVP suites | 0 | 0 | 0 | Deferred until Stage 1 exit |
