# Stage 1 Starter Kit Validation Report

**Date:** 2026-12-25 (UTC)  
**Branch:** `stage1/reverse-engineering-audit`  
**Base commit:** `bb68ff40e81c2cfe6115c1fc2bc250088541955e` (`main`)  
**Scope:** Cross-check supplied Stage 1 starter kit documents against repository contents, local VM artifacts, and read-only public GitHub metadata.

---

## 1. Repository Inventory Check

All 9 starter kit files exist at the repository root (without modifications):

| Path | Present | Matches starter kit ZIP | Notes |
|---|---|---|---|
| `README.md` | Yes | Yes | Replaced initial 12-byte placeholder in commit `bb68ff4` |
| `antigravity/MOBILE_WORKFLOW.md` | Yes | Yes | Recommends **private** repo and `docs/` hierarchy |
| `antigravity/STAGE1_AGENT_PROMPT.md` | Yes | Yes | Defines 8 product constraints, 10 evidence rules, 10 tasks |
| `audit/MUSEHUB_3.7.0_STATIC_AUDIT.md` | Yes | Yes | References `MuseHub-Android-v3.7.0.apk` (SHA-256 `1b9532c8...51694f`) |
| `audit/COMPETITOR_EVIDENCE_REGISTER.md` | Yes | Yes | Covers 6 apps, SHAs, and candidate GitHub repos |
| `project/DECISIONS.md` | Yes | Yes | 9 ratified constraints, 10 open Stage 1 decisions |
| `project/STAGE1_EXIT_CRITERIA.md` | Yes | Yes | 12 unchecked exit criteria |
| `testing/PRO_FEATURE_TEST_MATRIX.md` | Yes | Yes | 28 tests (`PRO-001`–`PRO-028`), all `NOT RUN` |
| `testing/BETA_FEATURE_TEST_MATRIX.md` | Yes | Yes | 6 tests (`BETA-001`–`BETA-006`), all `NOT RUN` |

**Starter kit preservation:** None of the 9 starter kit files above were modified or deleted in this branch. All Stage 1 deliverables are added under `docs/`.

---

## 2. Artifact Presence Check (Local VM)

| Artifact | Expected location / SHA-256 | Present in VM / repo | Impact |
|---|---|---|---|
| `MUSE_NEXUS_STAGE1.zip` | Attached in `/home/antigravity/upload/` | Yes (already extracted to `main`) | Complete |
| `MuseHub-Android-v3.7.0.apk` | `1b9532c8c26e56424b94837666a408a2101db5b81d75262240ea1ce96f51694f` | **No** | Cannot run `aapt2`, `apksigner`, `dexdump`, or verify manifest/resources/DEX directly in this run |
| Earlier competitor APKs (5) | See `audit/COMPETITOR_EVIDENCE_REGISTER.md` | **No** | Prior SHA-256 values retained as inherited notes; not re-hashed in this run |

---

## 3. Public Repository Metadata Cross-Check (Evidence Class: B)

Read-only metadata queried via `gh api` on **2026-12-25 UTC** (no code copied or downloaded):

| Product | Repository | Default Branch | Latest Commit SHA (2026-12-25) | GitHub SPDX License | Root `NOTICE` | Notable Discrepancy / Update vs Starter Kit |
|---|---|---|---|---|---|---|
| Muse Switcher | `lucaisgrowing/muse-switcher` | `main` | `a6bd6b672a4910d9e615f0b32e478b60c33d8bac` | `MIT` (`LICENSE` blob `ec55496b...`) | Not found (HTTP 404) | Latest release tag `v1.9.7` (2026-12-23) includes `Muse-Switcher-1.9.7-Android.apk`; no `.sha256` asset published for the Android APK in `v1.9.7` (only macOS `.dmg`/`.zip` have `.sha256`). |
| Muse Workspace | `ncholis/muse-workspace` | `main` | `95c8c6321ac40f32a95d0f169e105ededb5fda2d` | `MIT` (`LICENSE` blob `772a26a8...`) | Not found (HTTP 404) | Desktop releases (`v0.7.0`) and Android beta releases (`android-v0.1.0-beta11`, asset `MuseWorkspace-beta.apk` + `Apache-2.0.txt`) are versioned separately! Must verify exact beta APK SHA-256 (`93247196...`) against release tag. |
| MuseDeck | `moccalatte/muse-deck` | `main` | `3335fc693ad7137815b248d81266697fe648c3d6` | `MIT` (`LICENSE` blob `40759122...`) | Not found (HTTP 404) | Both `v0.3.7` (commit `8e1a8b14...`, 2026-12-20) and `v0.4.0` (commit `2c229da5...`, 2026-12-21) publish `MuseDeck-*-android.apk` and `SHA256SUMS.txt`. Starter kit inspected `0.3.7` APK only; `0.4.0` notes remain uninspected at APK level. |
| Multi.Agent | `ldjx7/multi-agent-account-manager` | `main` | `840e09c8167ceb8fa863203ca14fc0ea39787995` | **`Apache-2.0`** (`LICENSE` blob `8c40ae25...`) | Not found (HTTP 404) | **Updated vs starter kit:** Starter kit stated "LICENSE not retrieved". Public GitHub API now reports `Apache-2.0`. Latest release is `v0.9.14` (2026-12-24), whereas starter kit APK was `0.5.0`. Do **not** copy code until full LICENSE text, transitive deps, and exact commit-to-APK mapping are verified. |
| Musenatix | `fnatyx/musenatix` | `master` | `24aa59a3efb340eccbfde851bbe0ecf346918acb` | **NONE** (HTTP 404 on `/license`) | N/A | Latest release is `v1.1.4` (2026-12-21), whereas starter kit APK was `1.1.3`. **Strict NO-COPY gate remains active.** |
| MuseHub releases | `andikachr/muse-hub-releases` | `main` | `cd745137ce21b7427a6d106a7246a6137af217e6` | **NONE** (HTTP 404 on `/license`) | N/A | README explicitly confirms source code is not published (`"Kode sumber Muse Hub tidak dipublikasikan di sini."`). Release `v3.7.0` (2026-12-24T12:27:15Z) lists `MuseHub-Android-v3.7.0.apk` SHA-256 `1b9532c8c26e56424b94837666a408a2101db5b81d75262240ea1ce96f51694f` — **exact match** with starter kit `audit/MUSEHUB_3.7.0_STATIC_AUDIT.md`. Note: README body still references v3.6.0 download links, while Release `v3.7.0` notes are newer; Electron build is stated as still at `3.4.7`. |

---

## 4. Documented Inconsistencies & Warnings Found

1. **Repository visibility mismatch:** `teddytohari/muse-nexus` is currently **PUBLIC** (`visibility: "PUBLIC"`). Both `README.md` and `antigravity/MOBILE_WORKFLOW.md` instruct keeping the repo **private** until ownership, licenses, and release strategy are settled. (No secrets exist in the repo today.)
2. **MuseHub Free account slot conflict (3 vs 5):** `audit/MUSEHUB_3.7.0_STATIC_AUDIT.md` notes embedded strings mention Free 3 slots in one context and Free 5 / Pro 15 in another. Public `v3.7.0`/README metadata (Class B) says Free 5 / Pro 15. **Status: UNRESOLVED on Android v3.7.0 runtime** — do not silently reconcile; must be verified via `PRO-001`.
3. **MuseHub platform divergence (Android vs Windows vs Electron):** Public README explicitly confirms Electron is behind at `3.4.7` and Windows behavior (e.g., floating approval window, portable/setup exe, tray, Muse extension tab control, bundled WireGuard loopback test) must not be assumed identical to Android `v3.7.0`.
4. **MuseHub license verification conflict:** Starter kit notes local digital-signature verification without server alongside revocation-list and grace-period strings. Public README (Class B) describes periodic online check, revocation downgrade to Free, and grace period when offline — and release `v3.7.0` notes honestly state the first real paid Pro purchase/auto-activation flow has not yet been tested end-to-end. Runtime verification on Android `v3.7.0` is **REQUIRED** (`PRO-002`, `PRO-003`, `PRO-004`, `PRO-026`).
5. **MuseHub Android v3.7.0 manifest/resources/signing gap:** `AndroidManifest.xml`, `resources.arsc`, full DEX class/method inventory, and APK signing certificate have **not** been decoded yet. Note that public README states APK v3.6.0+ switched from debug signing to a Gege Vision release key (Class B, unverified against v3.7.0 APK signature until `apksigner verify` runs).
6. **Multi.Agent license update:** Starter kit reports `LICENSE not retrieved`; GitHub API now shows `Apache-2.0`. Still requires human review of full license text and `0.5.0` vs `v0.9.14` mapping before any reuse consideration.
7. **MuseDeck APK vs notes mismatch:** Inspected APK is `0.3.7` (`c8f26fbe...`), while `0.4.0` claims came from release notes/screenshots. GitHub confirms `v0.4.0` tag (`2c229da5...`) exists with `MuseDeck-0.4.0-android.apk` and `SHA256SUMS.txt`.
8. **Missing `docs/` structure:** Starter kit placed files in top-level `audit/`, `testing/`, `project/`, `antigravity/`, while `MOBILE_WORKFLOW.md` recommends `docs/{audit,product,architecture,security,testing,decisions}/`. This branch creates `docs/{audit,product,security,testing}/` without moving or overwriting starter kit files.

---

## 5. Validation Checks Actually Run vs Not Run

| Check | Status | Result |
|---|---|---|
| Read all 9 starter kit files | **RUN** | Complete; no missing files or broken internal references found |
| Verify `teddytohari/muse-nexus` git status & branch | **RUN** | Clean `main` at `bb68ff4`, branched to `stage1/reverse-engineering-audit` |
| Check secret-like strings in starter kit docs | **RUN** | No real keys, cookies, tokens, or credentials present |
| Query read-only public GitHub metadata for 6 repos | **RUN** | Complete (logged in Section 3 above) |
| Check preinstalled Android SDK / APK tools in VM | **RUN** | `aapt`, `aapt2` (2.19), `apksigner` (0.9), `dexdump`, `adb` (37.0.1), `gradle` (8.8), `java` (21.0.13) present under `/opt/android-sdk/build-tools/35.0.0` (not on default `PATH`). `jadx`, `apktool`, `baksmali`, `smali` not installed. |
| Hash / decode `MuseHub-Android-v3.7.0.apk` | **NOT RUN** | Blocked: APK file not present in workspace or `/home/antigravity/upload/` |
| Dynamic tests (`PRO-001`–`PRO-028`, `BETA-001`–`BETA-006`) | **NOT RUN** | Blocked: no APK, test device/emulator, or disposable test accounts available in this session |
