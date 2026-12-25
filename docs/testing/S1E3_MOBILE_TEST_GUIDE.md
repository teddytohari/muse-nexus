# MUSE NEXUS — S1-E3 Mobile-Only Test Guide (No PC / No ADB)

**Last updated:** 2026-12-25 (UTC)  
**Target build:** `MuseHub-Android-v3.7.0.apk` (already installed on tester's single Android phone)  
**Mode:** 100% phone-only manual testing + ChatGPT analysis + Antigravity documentation updates.  
**Important boundary:** Antigravity Remote Agents **cannot** access your Android phone, run `adb`, or read `logcat`. Every runtime result comes strictly from your manual execution and submitted evidence.

---

## 1. Safety Rules (Read Before Testing)

1. **Use only your own authorized test accounts** — never test on someone else's account.
2. **Use disposable, low-spend-cap API keys** for `PRO-013`–`016` and `BETA-001`. Revoke them right after testing.
3. **Never send mass/spam messages** — keep Broadcast (`PRO-005`/`006`) and Task Chain (`PRO-007`–`009`) to 2–3 harmless marker prompts between your own test accounts.
4. **Never bypass licensing, auth, CAPTCHAs, or rate limits.**
5. **Never run malicious payloads or untrusted scripts** from skill `.md` files (`PRO-011`/`012`).
6. **Never test third-party MCP/relay/VPN servers without permission** — only use servers/configs you own or authorize.
7. **Do NOT clear app data or uninstall MuseHub** until your current test wave is finished and screenshots are saved.
8. **Redact secrets before sharing:** blur/crop API keys, license keys, pairing tokens, emails, cookies, and public IP addresses before sending screenshots to ChatGPT or Antigravity.

---

## 2. Device Preparation (Phone Only, ~3 Minutes)

1. Open **Android Settings → Apps → Muse Hub**:
   - Confirm Version displays **`3.7.0`**.
   - Check **Permissions** (record which are Granted / Denied right now before changing anything).
   - Check **Storage & cache** (note current App size / User data MB as baseline).
2. Open **Android Settings → About phone**:
   - Record **Model**, **Android version**, and **RAM total** (e.g., `6 GB` / `8 GB`).
   - Record **Android System WebView** version (`Settings → Apps → Android System WebView`).
3. Turn **Do Not Disturb** off during notification/Scheduled Send tests (`SUP-002`).
4. Make sure you have **screen capture** and **screen recording** working (Android Quick Settings).
5. Create a dedicated album/folder in Gallery named `MUSE-S1E3` for screenshots so nothing gets lost.
6. *Optional (for RAM/performance only):* See [S1E3_MANUAL_PERFORMANCE_GUIDE.md](S1E3_MANUAL_PERFORMANCE_GUIDE.md) to enable **Developer options → Running services** directly on the phone (no PC needed).

---

## 3. Test Account & Input Preparation

- **Accounts:** Prepare 2–3 authorized dummy/test accounts (minimum 1 logged-in + 1 signed-out for `PRO-006`). For `PRO-001` (Free 5 vs stale 3 conflict), you only need to add slot cards up to the block dialog (dummy labels allowed if adding cards doesn't require real login first; note honestly whether login is required!).
- **Harmless prompt markers:** Use short timestamped tags so you can prove zero duplicates and exact handoff:
  - Broadcast: `MN-BC-005-<jam>`
  - Task Chain Step 1: `Balas dengan kode exact: TOKEN-S1. Jangan tambah teks lain.`
  - Long text test (`PRO-008`): Ask Step 1 for 2,000+ characters ending with `END-MARKER-99`.
- **Disposable API key (optional wave):** 1 low-cap key (e.g., Gemini/OpenAI/Anthropic/DeepSeek) for `PRO-013`–`015` and `BETA-001`, plus 1 obviously fake string `invalid-test-key-000` for negative error tests.
- **Settings backup safety check:** Save exported JSON files somewhere easy to open in a phone text viewer/Files app so you can search for secret substrings (e.g., your fake key label) without a PC.

---

## 4. Recommended Testing Waves (Easiest → Hardest)

Execute in small batches (5–15 minutes per wave) so you never lose context or burn battery:

1. **Wave 1 — Safe Zero-Cost Baseline (1 HP, Free tier, ~10 min):**
   `BASE-001` → `BASE-002` → `BASE-003` → `PRO-017` → `SUP-003` → `BETA-006` → `PRO-020` → `PRO-022` → `PRO-023`
2. **Wave 2 — Free Limits, Skills & Exports (1 HP, ~15 min):**
   `PRO-001` *(Free cap check — 3 vs 5!)* → `PRO-010` *(Free refusal copy)* → `PRO-011` → `PRO-012` → `PRO-027` → `SLOT-001` → `SUP-001`
3. **Wave 3 — Local Beta & Safety (1 HP, no extra server, ~15 min):**
   `BETA-005` *(Voice Notes)* → `SUP-002` *(Scheduled Send queue)* → `SEC-001` → `SEC-002` → `PRO-028` *(Manual RAM baseline)* → `PERF-001`–`003`
4. **Wave 4 — Pro License & Core Pro (only if valid test Pro license available):**
   `PRO-002` → `PRO-003` *(invalid key first!)* → `PRO-004` *(offline mode)* → `PRO-001` *(Pro 15 cap)* → `PRO-005` → `PRO-006` → `BC-001` → `PRO-024` → `PRO-007` → `PRO-008` → `PRO-009` → `PRO-025` → `PRO-018` → `PRO-019` → `PRO-021`
5. **Wave 5 — API Key Vault & AI Lain (only if disposable API key available):**
   `PRO-013` → `VAULT-001` → `PRO-014` → `BETA-001` → `PRO-015` → `PRO-016`
6. **Wave 6 — External Server / 2nd Device (skip & mark `BLOCKED` if unavailable):**
   `BETA-002` *(own MCP/REST test server)*, `BETA-003` *(2nd phone for Pairing)*, `BETA-004` *(own WireGuard config)*, `SUP-004` *(local test proxy)*, `PRO-026` *(4 devices for license cap)*, `SEC-003` *(controlled test page)*.

---

## 5. Evidence Types & Classification Rules

### Evidence Level (Record Honestly in Every Result)
| Level | Meaning |
|---|---|
| `Static code evidence` | From S1-E1/S1-E2 APK/JADX/bytecode analysis **only** (never counts as runtime verified!) |
| `User observed` | Tester observed behavior directly on phone and wrote exact notes |
| `Screenshot verified` | Tester attached redacted screenshot(s) or screen recording matching the claim |
| `Log verified` | Tester attached sanitized error text / app diagnostics export / system crash notice *(ADB/logcat NOT required)* |
| `Runtime verified` | Claim confirmed on the running MuseHub v3.7.0 app with `User observed` **and** matching screenshot/recording/error text |

> **Hard rule:** Never mark any test `PASS` or `Runtime verified` solely from static code analysis (`S1-E1`/`S1-E2`).

### Test Outcome Classification
- **`PASS`** — Actual behavior matches Expected Result with evidence attached.
- **`FAIL`** — Actual behavior contradicts Expected Result, crashes, leaks data, or shows false success.
- **`BLOCKED`** — Cannot run right now (needs Pro license, 2nd phone, own WireGuard/MCP server, API key, etc.). State exact blocker.
- **`PARTIAL`** — Core path works, minor/partial caveat or unverified sub-check remains.
- **`NOT RUN`** — Not executed yet.

### Severity Scale
- **S0 (Critical):** Credential/session/secret leak, unintended cross-account bleed, silent data loss, fake security approval.
- **S1 (High):** Broken Pro entitlement, duplicate sends, unrecoverable job/chain, crash/freeze, false success indicator.
- **S2 (Medium):** Misleading copy (e.g., Free 3 vs 5 mismatch), truncation UX gap, inaccuracy in counts/quotas, missing cancel/retry.
- **S3 (Low):** Minor wording or cosmetic UI friction.

---

## 6. How to Report Results & Errors (Workflow: HP → ChatGPT → Antigravity)

```text
1. Run 1–5 tests on your Android phone following S1E3_MOBILE_TEST_MATRIX.md
2. Capture redacted screenshot(s) / screen recording (crop/blur keys, emails, IPs)
3. Fill the Actual Result template below and send to ChatGPT
4. ChatGPT analyzes findings, spots gaps/severity, and formats a clean update batch
5. Paste the verified update batch to Antigravity Remote Agent
6. Antigravity updates S1E3_MOBILE_TEST_MATRIX.md, S1E3_EVIDENCE_REGISTER.md,
   S1E3_RUNTIME_TEST_REPORT.md, and EVIDENCE_LEDGER.md on branch stage1/reverse-engineering-audit
```

### Copy-Paste Actual Result Template (Send 1 Block per Test)

```text
Test ID: <e.g., PRO-001>
Date / Time (WIB): <YYYY-MM-DD HH:MM>
Device: <Brand/Model | Android X | RAM X GB | WebView vX>
MuseHub tier & version: <Free / Pro | v3.7.0>
Network: <Wi-Fi / Cellular / Airplane mode>
Status: <PASS / FAIL / PARTIAL / BLOCKED>
Evidence level: <User observed / Screenshot verified / Log verified / Runtime verified>
Steps actually performed:
1. ...
2. ...
Actual result (exact text/messages seen):
...
Error message (verbatim, redact secrets):
<none or exact text>
Evidence attached (file name or description, redacted):
<e.g., screenshot_PRO001_dialog.png>
Severity (if FAIL/PARTIAL): <S0 / S1 / S2 / S3>
Notes / Questions for ChatGPT:
...
```

### Error Reporting Tips (No ADB Needed)
- Copy the **exact wording** (Indonesian or English) of any toast, dialog, or banner.
- If the app crashes/closes, note what Android shows (e.g., *"Muse Hub keeps stopping"* / *"isn't responding"* → screenshot if possible) and note whether data survived when you reopened it.
- If **Muse Hub → Diagnostics / Lapor Bug** exists, inspect any preview text before sharing to be **100% sure** no API key, email, or cookie is inside it.
- Record **reproduction rate** (`1/1`, `2/3`, etc.) and whether you were on Free vs Pro.
