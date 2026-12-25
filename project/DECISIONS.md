# MUSE NEXUS — Ratified Decisions and Open Questions

## Ratified

- Product name: MUSE NEXUS (working name; trademark/name clearance before public release).
- Platform sequence: Android first; desktop and web follow.
- Architecture: local-first, provider-agnostic, modular.
- MVP requires multi-provider support with at least two qualified adapters passing conformance tests.
- Prefer official API/OAuth paths; browser-session support is capability-limited and isolated.
- Android stack: Kotlin + Jetpack Compose.
- Keep domain contracts platform-independent.
- Optional cloud/self-hosted sync is an architectural target; sync is opt-in and not required for first local MVP.
- No copying competitor code before exact source, binary correspondence, license, notices and dependency audit.

## Open decisions for Stage 1

1. Minimum Android version and target device memory budget.
2. Which two initial providers have lawful, stable, testable API/OAuth paths.
3. Whether any browser session adapter is required in MVP and what limitations apply.
4. Exact account/session isolation model supported by Android WebView versions.
5. Database and encryption/key recovery design.
6. Task state machine, idempotency and retry semantics.
7. Skill package format, trust levels, signature/provenance and rollback.
8. Whether MCP is MVP or P1 after core task model stabilizes.
9. What usage/quota metrics can be collected reliably from each provider.
10. Build/test environment available through Antigravity cloud vs paired workstation.
