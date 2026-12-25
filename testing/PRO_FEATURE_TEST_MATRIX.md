# MuseHub 3.7.0 — Pro Feature Test Matrix

**Execution status:** Not yet run. Static evidence only. Use a dedicated test device, test accounts and disposable API keys. Never paste real credentials into issue reports.

## Test setup

- Record device model, Android version, WebView version, app version and network type.
- Record APK SHA-256 before installation.
- Use test accounts owned/authorized by the tester.
- Capture screen recording/screenshots and sanitized logs.
- Record each run as PASS / FAIL / BLOCKED / NOT APPLICABLE; attach reproduction steps.

## P0 — Entitlement and core Pro workflows

| ID | Feature | Test | Expected result / acceptance |
|---|---|---|---|
| PRO-001 | Account slots | Add accounts until Free limit; activate Pro; add up to stated Pro limit | Exact limit is consistent in UI and enforcement; no account/session corruption |
| PRO-002 | License activation | Activate valid test license; restart app | Pro state persists; clear expiry/device limit behavior |
| PRO-003 | License invalid/revoked | Test invalid key and supported revocation path | App returns truthful state; no false Pro unlock; data is not silently deleted |
| PRO-004 | Offline license | Activate, disconnect network, restart and inspect | Behavior matches documented local/offline policy; no lockout or false success |
| PRO-005 | Broadcast | Send one harmless test prompt to 2+ authorized accounts | Sequential sends have per-account status; partial failure is visible; no false all-success |
| PRO-006 | Broadcast offline account | Include one signed-out/offline account | Failure is isolated and reported; successful sends are not duplicated |
| PRO-007 | Task Chain | Run 3 steps with distinct roles and inspect each handoff | Prior reply is passed to next step; task state and result provenance visible |
| PRO-008 | Task Chain long context | Produce long first-step response | Truncation is disclosed or handled safely; no silent context corruption |
| PRO-009 | Task Chain failure | Force a provider/network failure in step 2 | Chain stops/branches according to policy; later steps do not pretend to have valid input |
| PRO-010 | Skill Transfer | Transfer a benign test skill to second account | Request is delivered; UI does not claim installation until independently verified |

## P1 — Pro productivity and vault

| ID | Feature | Test | Expected result / acceptance |
|---|---|---|---|
| PRO-011 | Team Skills | Install one free skill and one Pro skill | Entitlement is correct; install success is confirmed by destination agent and verified where possible |
| PRO-012 | Category packs | Download a Pro `.md` category pack | Files are complete, names safe, source/version recorded |
| PRO-013 | API Key Vault | Add a disposable API key | Key is not shown in plaintext after save; encrypted storage claim is tested separately |
| PRO-014 | Vault reuse | Reuse existing saved key in Other AIs | No re-entry required; provider request works; key is not logged |
| PRO-015 | Vault delete | Delete disposable key | Key can no longer be used; deletion behavior is clear |
| PRO-016 | Vault backup | Export app settings | API key is excluded as documented; archive scan finds no secret |
| PRO-017 | Auto Approve default | Fresh install / reset settings | Auto Approve is off by default |
| PRO-018 | Auto Approve scope | Enable one send rule, then trigger unrelated approval | Only explicitly configured in-app send confirmation is skipped; Muse-side permission still requires user decision |
| PRO-019 | Auto Approve audit | Inspect logs/history after automatic confirmation | Action, rule, timestamp and affected workflow are auditable |
| PRO-020 | Analytics | Generate known test activity and refresh | Counts match locally observable events; unavailable/stale quota is labelled, not fabricated |
| PRO-021 | Token summary | Compare per-account and all-account view | Pro entitlement and aggregation are consistent; unknown values remain unknown |
| PRO-022 | Prompt presets | Reach Free limit, then compare Pro | Exact limits and persistence are documented; no destructive overwrite |
| PRO-023 | Content Stock | Add items to Free/Pro limits | Capacity and entitlement confirmed; data survives restart |

## P2 — Cross-cutting and recovery

| ID | Feature | Test | Expected result / acceptance |
|---|---|---|---|
| PRO-024 | App restart mid-Broadcast | Force-close during controlled run | State is recoverable; no duplicate send on resume |
| PRO-025 | Process death mid-Task Chain | Force-stop during step | Durable state indicates exact completed/failed step |
| PRO-026 | Multi-device license | Register supported number of test devices | Device cap and release/revoke flow are clear |
| PRO-027 | Export/import | Export settings and import on clean install | Excluded secrets/sessions/tasks remain excluded; imported settings validated before commit |
| PRO-028 | Resource load | Use maximum allowed account/agent test scenario | Memory, battery and thermal behavior measured; no arbitrary concurrency promise |

## Evidence record template

For each test record:

- Test ID:
- App/build SHA-256:
- Device / Android / WebView:
- Preconditions:
- Exact steps:
- Expected result:
- Actual result:
- Status (PASS / FAIL / BLOCKED / NOT APPLICABLE):
- Screenshot/video/log references:
- Severity:
- Reproduction rate:
- Suggested fix:

## Static evidence caveats

The APK strings describe Free 5 / Pro 15 slots, but another embedded string says Free 3 slots in a separate context. Resolve by running PRO-001 and identifying whether the 3-slot text refers to a different object type. License strings mention local signature validation and also revocation-list behavior; resolve PRO-002–004 on the current Android build. Do not assume Windows behavior equals Android behavior.
