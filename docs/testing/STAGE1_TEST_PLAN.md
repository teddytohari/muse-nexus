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
- **Target:** `MuseHub-Android-v3.7.0.apk` + competitor candidate repos before any reuse.
- **Completed (`S1-E1` & `S1-E2`, 2026-12-25 UTC):**
  - Verified SHA-256 (`1b9532c8...51694f`), signing (`v3`, RSA-4096 Gege Vision), `AndroidManifest.xml`, permissions, `allowBackup=false`, `usesCleartextTraffic=false`, 15 `:akun_slot*` processes.
  - Decompiled `classes.dex` cleanly with JADX `1.5.7` (0 errors/warnings; 105 app `.java` files) and cross-checked key `try/finally` blocks with `dexdump -d`.
  - Audited Keystore/AES-GCM, PBKDF2 (`210,000` iter + AAD), `HubBridge` (6 `@JavascriptInterface` methods), `Lisensi`/`Preferensi`, `BroadcastJob`/`RantaiTugas`, `McpHub`, `Pairing`, `MesinVpn`, `RuangActivity`, `PanggilanActivity`, and `assets/katalog-skill.json` (213 vs 214 `.md` files).
  - Checked public GitHub metadata for 6 competitor repos (Class B).
- **Remaining static gaps:**
  - Deep-audit `Pembaruan.java` / `PembaruanOtomatis.java` (`REQUEST_INSTALL_PACKAGES` SHA-256 verification).
  - APK-to-commit mapping & SBOM/dependency license audit for MIT/Apache-2.0 candidates before any reuse.
- **Current status:** **Static APK audit `DONE` (except `Pembaruan.java` deep check); competitor reuse audit `PARTIAL`.**

### Track 2 — Dynamic Functional Audit (Pro, Beta, Core)
- **Target:** Clean dedicated test device/emulator running `MuseHub-Android-v3.7.0.apk` with authorized dummy accounts and disposable low-cap API keys.
- **Scope:**
  - Execute `PRO-001`–`028` (focus first on P0: `PRO-001` Free 5 vs stale 3 copy, `PRO-002`–`004` license offline/revocation, `PRO-005`–`010` Broadcast 120s timeout / Task Chain 1,500-char truncation / Skill Transfer prompt-only).
  - Execute `BETA-001`–`006` (note S1-E2 static findings: `BETA-001` non-streaming only, `BETA-002` custom REST dashboard not MCP JSON-RPC, `BETA-006` Calls is local timer placeholder).
  - Execute `SUP-001`–`004` (15-process isolation, scheduled send queue, non-Pro decisions, proxy scope incl. `DownloadManager`).
- **Pass gate:** Every test recorded with `apk_sha256`, device/Android/WebView version, exact steps, actual result, sanitized screenshots/logs, and status (`PASS`/`FAIL`/`BLOCKED`/`N/A`).
- **Current status:** **`NOT RUN`**.

### Track 3 — Security & Privacy Track
- **Target:** Threats `TM-01`–`TM-15` in [STAGE1_THREAT_MODEL.md](../security/STAGE1_THREAT_MODEL.md) plus S1-E2 static audit targets:
  - **Account Isolation:** Verify zero cookie/localStorage/IndexedDB bleed across `:akun_slot1`–`:akun_slot15` (`SUP-001`).
  - **`HubBridge` origin abuse test:** Confirm whether a non-`muse.ai` page in main or popup WebView can spoof `window.HubBridge.onKuota(...)`, overwrite `avatarUrl` via `onAvatar(...)`, or bloat `Diagnostik` logs (static audit says YES — dynamic confirmation needed).
  - **Plaintext store inspection (test device only):** Confirm `preferensi.json` & `bridge-token.txt` protection boundaries and Android 12+ device-transfer exclusion (`allowBackup=false`, no `data_extraction_rules.xml`).
  - **Secret Redaction:** Grep sanitized `logcat`, crash text, UI errors, and exported settings archive for disposable API keys, pairing tokens, and license keys (`PRO-013`, `016`, `BETA-001`–`003`).
  - **Network Fail-Closed:** Check `DownloadManager` vs WebView `ProxyController` routing, broken proxy blocking, IPv4/IPv6/DNS leaks on WireGuard drop (`BETA-004`, `SUP-004`), and TLS rejection on invalid cert (`BETA-002`).
  - **Supply-Chain & Prompt Injection:** Benign prompt-injection fixture inside test skill `.md` / Step 1 chain output must NOT trigger tool execution or leak Vault key.
  - **Auto Approve Scope:** Confirm default OFF and zero bypass of Muse-side permissions (`PRO-017`–`019`).
- **Pass gate:** Zero unresolved S0 findings before moving any pattern into MUSE NEXUS MVP.
- **Current status:** **Static code audit `DONE` (`S1-E2`); dynamic security tests `NOT RUN`.**

### Track 4 — Constrained-Device Resource & Reliability Track
- **Target:** Representative constrained Android device (specify exact RAM/SoC once Open Decision #1 is ratified — e.g., 4 GB RAM, Android 10–14).
- **Measurements (via `adb shell dumpsys meminfo`, `batterystats`, `gfxinfo`):**
  - Baseline idle PSS RAM & cold-start time.
  - **Multi-process PSS RAM scaling** at 1, 3, 5 (and 10/15 if Pro) `:akun_slotN` processes active simultaneously.
  - Memory reclaimed after Sleep mode / process teardown.
  - Background behavior, Doze alarm accuracy (`SUP-002`), process death mid-Broadcast (`PRO-024`) and mid-Task Chain (`PRO-025`).
  - Thermal/frame-jank observations during 10-minute multi-account active run (`PRO-028`).
- **Pass gate:** Measurable RAM/concurrency budget established to inform MUSE NEXUS scheduler limits.
- **Current status:** **`NOT RUN`**.

### Track 5 — Regression & Conformance Track (For Future MUSE NEXUS PoC)
- **Target:** MUSE NEXUS future `core-domain` + `provider-adapters` + `app-android` (NOT scaffolded in Stage 1).
- **Planned automated suites (once Stage 1 exits):**
  - Domain unit tests: task state machine transitions, idempotency keys, retry/halt rules, provenance tags, allowlist export serializer.
  - Provider adapter contract tests: streaming SSE, cancellation, error taxonomy (401/403/429/5xx), tool schema validation, honest `usage`/`quota` nullability.
  - Security regression tests: redaction interceptor, Zip Slip rejection, Keystore wrapper instrumentation test, origin-scoped WebView bridge, default-OFF auto-approve.
- **Current status:** **NOT STARTED** (blocked on Stage 1 exit approval).

---

## 2. Test Environment Requirements & Data Handling (Adapted for `S1-E3` Mobile-Only)

| Requirement | Actual Constraint / Detail |
|---|---|
| Test device | **1 Android phone only** (MuseHub `v3.7.0` already installed). **No PC, no direct `adb`, no emulator.** |
| Tooling | Phone-only manual execution via [S1E3_MOBILE_TEST_GUIDE.md](S1E3_MOBILE_TEST_GUIDE.md), [S1E3_MOBILE_TEST_MATRIX.md](S1E3_MOBILE_TEST_MATRIX.md) (50 cases, Suites A–S), and [S1E3_MANUAL_PERFORMANCE_GUIDE.md](S1E3_MANUAL_PERFORMANCE_GUIDE.md) (`Running services` / Battery / Storage). |
| Workflow | **HP (manual test + redacted screenshots) → ChatGPT (analysis) → Antigravity (doc/register update)** |
| Accounts | Authorized dummy test accounts only (never spam or test unauthorized accounts) |
| API keys | Disposable keys with strict low spend cap; revoke immediately after Wave 5 |
| Log hygiene | **ADB/`logcat` NOT required.** Redact API keys, cookies, emails, license keys, pairing tokens, and public IPs before sharing screenshots |
| Evidence storage | Keep unredacted screenshots **out of public GitHub**; record sanitized findings in [S1E3_EVIDENCE_REGISTER.md](S1E3_EVIDENCE_REGISTER.md) |

---

## 3. Execution Summary

| Track | Total Planned Items | Executed | Passed | Failed | Blocked / Not Run |
|---|---:|---:|---:|---:|---:|
| Track 1 — Static & Supply Chain | `S1-E1` (6 APK steps) + `S1-E2` (JADX + deep audit) + `Pembaruan` + 6 repo metadata | `S1-E1`, `S1-E2`, 6 repo metadata | Static checks verified | 0 (findings logged) | `Pembaruan` deep check + competitor SBOM/commit match |
| Track 2 — Dynamic Functional (`S1-E3` Suites A–Q) | 43 mobile cases (incl. `PRO-001`–`027`, `BETA-001`–`006`, `SUP-001`–`004`) | 0 | 0 | 0 | **43 (`NOT RUN`)** |
| Track 3 — Security & Privacy (`S1-E3` Suite R + static `TM-01`–`15`) | 15 threat areas + 3 mobile WebView checks (`SEC-001`–`003`) | Static code audit (`S1-E2`) | 0 dynamic | 0 dynamic | **Dynamic `NOT RUN`** (`SEC-003` needs controlled test host) |
| Track 4 — Resource & Reliability (`S1-E3` Suite S) | 4 manual checks (`PRO-028`, `PERF-001`–`003`) via Android Settings | 0 | 0 | 0 | **4 (`NOT RUN`)** |
| Track 5 — Regression & Conformance | Future MVP suites | 0 | 0 | 0 | Deferred until Stage 1 exit |
