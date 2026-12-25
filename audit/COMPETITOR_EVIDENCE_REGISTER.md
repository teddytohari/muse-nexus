# Competitor Evidence Register

This register combines earlier APK inspection notes, supplied release material/screenshots, and public repository metadata. It is not proof that every advertised feature works in the exact APK version.

## Artifact inventory

| Product/version | Inspected artifact | SHA-256 | Important limitation |
|---|---|---|---|
| MuseHub Android 3.7.0 | Current APK supplied in this stage | `1b9532c8c26e56424b94837666a408a2101db5b81d75262240ea1ce96f51694f` | Current static pass; dynamic tests pending |
| Muse Switcher 1.9.7 | Earlier APK | `08e755064b4f080e49fc86dc2edf6b9542f3e43b180d4c8a6ba004a1d32945b5` | APK archive/DEX strings plus release notes; desktop/Android parity not assumed |
| Muse Workspace beta APK | Earlier APK | `9324719626dd2a35582d0e31578a2367f14eb4657448fc05bded533fc98498c8` | Exact APK-to-source commit not proven |
| Multi.Agent 0.5.0 | Earlier APK | `4620f9d37646da02576ceb246ed9c14b8e804d64e55378ac6069513a4cd071d0` | Candidate source/license unverified |
| Musenatix Free 1.1.3 | Earlier APK | `5aa6971cc4c80a8cfc3088ca6bfca894b45d30532befcec32a8496914e8531a0` | Candidate source/license unverified |
| MuseDeck 0.3.7 | Earlier APK | `c8f26fbe224bf42b882d5d170a5c29972ea4d4e05815077188f6e7ad5e22f8bb` | 0.4.0 notes came from user-supplied release material, not 0.4.0 APK inspection |

## Candidate repositories and reuse gate

| Product | Candidate repository | License status in prior audit | Reuse decision |
|---|---|---|---|
| Muse Switcher | https://github.com/lucaisgrowing/muse-switcher | MIT retrieved | Possible only after exact source-to-APK mapping, notices, dependencies and code review |
| Muse Workspace | https://github.com/ncholis/muse-workspace | MIT retrieved | Same; confirm beta APK corresponds to source tag/commit |
| MuseDeck | https://github.com/moccalatte/muse-deck | MIT retrieved | Same; inspected APK is 0.3.7, not 0.4.0 |
| Multi.Agent | https://github.com/ldjx7/multi-agent-account-manager | LICENSE not retrieved | No code copying until license is verified |
| Musenatix | https://github.com/fnatyx/musenatix | LICENSE not retrieved | No code copying until license is verified |
| MuseHub releases | https://github.com/andikachr/muse-hub-releases | README says source code is not published; license for source not established | Treat as release distribution only; do not claim source access |

## Feature strengths and blind spots

### Muse Switcher 1.9.7

Strengths reported/observed: isolated account containers, switching, quota/handoff, group-chat/commander patterns, SKILL.md, MCP/plugin handling, encrypted backup and WebDAV sync, desktop developer gateway/computer bridge in supplied recent notes, media pipeline and analytics. Public README also describes per-account proxy, provider presets, mobile companion/relay and usage analytics.

Blind spots: provider UI/API changes can break adapters; broad auto-approval is risky; local computer bridge and loopback gateway expand attack surface; backup/sync needs key lifecycle and recovery; Android/desktop parity must be measured.

### Muse Workspace beta

Strengths reported: account board, quota, Smart Groups (2–50 members), relay, approvals, skills/prompts, task scheduling, export. Android beta and desktop feature sets differ; earlier README notes Android WebView multi-profile dependency and no automatic standalone-session sync with desktop.

Blind spots: relay fan-out is not necessarily independent parallel reasoning; group size amplifies quota/latency; explicit context-sharing boundaries; Android beta constraints.

### Multi.Agent 0.5.0

Strengths reported from APK/candidate project: multi-provider profiles, WebView isolation, cookie import/export, per-account proxy, quota checks and group discussion.

Blind spots: large APK; imported cookies are bearer credentials; provider-specific behavior varies; exact license and APK/source mapping not verified; isolation requires runtime tests.

### MuseDeck

Strengths: isolated profiles, sleep/wake, Agent Radar, Decision Inbox, manual approvals, WireGuard VPN, fail-closed networking, privacy controls, downloads, encrypted backup and app lock. 0.4.0 additions were supplied in release notes/screenshots; APK inspected was 0.3.7.

Blind spots: global app VPN vs per-account routing; IP/DNS leak tests; stuck-state heuristics are not ground truth; sleep/wake must preserve sessions; privacy claims require verification.

### Musenatix Free

Strengths reported: account slots, Floating Dock, Muse Talk, warm slots, approval automation, VPN/IP checks and session recovery.

Blind spots: warm slots cost memory/battery; approval automation needs granular policy; account isolation must be tested; no code reuse until license verified.

### MuseHub 3.7.0

Strengths evidenced in APK: 213 skill catalogue, account/session features, API Key Vault, Broadcast, Task Chain, Team Skills, Skill Transfer, Analytics, Decisions, Auto Approve, MCP, VPN/proxy and scheduled-send features.

Blind spots: beta feature maturity, skill provenance, key security, status truthfulness, Android-specific scheduled-send limitation, incomplete audio call path, provider capability mismatch, resource usage and unclear runtime entitlement limits.

## Cross-product blind spots to solve in MUSE NEXUS

1. No unified capability registry proving what each provider/account can actually do.
2. Agent status often lacks dependency traces and actionable failure reasons.
3. Multi-agent consensus can amplify correlated errors; preserve evidence provenance and dissent.
4. Resource usage is often a setting rather than a scheduler constraint.
5. Session/cookie portability creates security and provider-policy risk.
6. Tool permissions need least privilege, per-agent scopes, expiry and audit trails.
7. Backup/sync key recovery and revocation are under-specified.
8. Android, desktop and web parity is easy to overclaim.
9. Cost/quota tracking is provider-dependent and may be approximate.
10. Plugin/skill/MCP supply-chain security is essential.

## Required before any code reuse

- Pin exact repository commit/tag for each binary.
- Obtain complete LICENSE and NOTICE files.
- Generate SBOM/dependency license report.
- Check native libraries and transitive licenses.
- Review auth, cookie storage, proxy/VPN, shell bridge, sync and update paths.
- Compare reproducible build output/signature/hash where possible.
- Keep a provenance ledger for every reused component.
