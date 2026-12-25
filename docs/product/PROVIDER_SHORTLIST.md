# MUSE NEXUS — Provider Shortlist & Evaluation Template

**Date:** 2026-12-25 (UTC)  
**Status:** **NO PROVIDERS FINALLY SELECTED YET.**  
**Ratified constraint (`project/DECISIONS.md`):** MVP requires multi-provider support with **at least two qualified adapters** passing conformance tests, preferring official API/OAuth paths.  
**Rule:** Do **not** commit to any provider without first verifying live official API availability, auth method, terms of service, quotas, streaming, tool calling, pricing, and test access directly from official vendor documentation.

---

## 1. Candidate Providers (To Be Evaluated Against Official Docs)

> Note: Pricing, exact free-tier quotas, and current model IDs change frequently. All unverified cells are marked **`U`** intentionally to avoid stale or fabricated claims.

| Candidate | Official API Path | Auth Mechanism | Terms / Mobile Client Review | Quotas / Rate Limits | Streaming (SSE) | Tool Calling / Structured Output | Pricing | Test Access (Low-Risk Key) | Stage 1 Disposition |
|---|---|---|---|---|---|---|---|---|---|
| **Google Gemini API** (Google AI Studio) | Official REST API (candidate — verify latest endpoint & SDK) | User-supplied API key (OAuth/Vertex separate) | **U** — review current Terms for BYOK Android apps | **U** — verify current RPM/TPM/free tier | **U** — verify streaming endpoint | **U** — verify function calling & JSON schema | **U** — verify current per-token rates | **U** — owner to confirm test key availability | **Candidate A (Verify first)** |
| **OpenAI API** | Official REST API (Responses / Chat Completions — verify current) | User-supplied API key | **U** — review current Usage/BYOK policy | **U** — verify tier limits & Retry-After headers | **U** — verify SSE & cancel semantics | **U** — verify tool calling & strict JSON | **U** — verify current per-token rates | **U** — owner to confirm test key availability | **Candidate B (Verify first)** |
| **Anthropic Messages API** | Official REST API | User-supplied API key | **U** — review current Commercial/BYOK Terms | **U** — verify tier limits | **U** — verify SSE event format | **U** — verify tool_use schema & limits | **U** — verify current per-token rates | **U** — owner to confirm test key availability | **Candidate C (Verify first)** |
| **DeepSeek API** | Official REST API (OpenAI-compatible format reported historically — verify) | User-supplied API key | **U** — review privacy, data residency & Terms | **U** — verify rate limits | **U** — verify SSE behavior | **U** — verify tool calling support | **U** — verify current pricing | **U** — owner to confirm test key availability | **Candidate D (Verify)** |
| **OpenRouter** (aggregator, optional) | Official REST API (multi-model gateway) | User-supplied API key / OAuth PKCE (verify) | **U** — review ToS & upstream data handling | **U** — verify aggregator + upstream limits | **U** — verify SSE passthrough | **U** — verify per-model capability passthrough | **U** — verify fee/markup model | **U** — owner to confirm | **Optional / P1 (Verify)** |
| **Self-hosted / Local (e.g., Ollama / OpenAI-compatible LAN)** | User-owned HTTP/HTTPS endpoint | None or user bearer token | User-controlled (no vendor ToS) | Device/server bound | **U** — verify chunked/SSE | **U** — varies by model | Free (user infra) | Easy local conformance fixture | **Test fixture / P1 candidate** |
| **Meta Muse (web/account surface)** | **U — Official public developer API NOT verified** | Web login / browser session | **U — HIGH RISK:** third-party repos state "not affiliated with Meta"; automated/session-extraction ToS risk unreviewed | **U** | **U** | **U** | **U** | **U** | **DO NOT implement in MVP core until official API or explicit legal/ToS review completes** |

---

## 2. Mandatory Evaluation Template (Complete One Card per Finalist)

Copy and fill this block after reading official vendor documentation (record URL + exact UTC retrieval date):

```markdown
### Provider Evaluation: <Provider Name>
- Official documentation URL(s):
- Terms of Service URL & retrieval date:
- Auth method supported for Android BYOK / OAuth (no embedded password harvesting):
- Does ToS permit user-owned API key use in a third-party Android client? (Yes / No / Unclear):
- Data retention / training policy on API traffic:
- Streaming protocol & cancellation behavior:
- Tool / function calling support & schema constraints:
- Usage / token telemetry returned in API response (`usage` object vs unavailable):
- Rate-limit headers exposed (`Retry-After`, remaining requests/tokens):
- Current pricing link (do not hardcode stale prices in app):
- Error taxonomy (401 invalid key, 402/403 quota/billing, 429 rate limit, 5xx transient):
- Regional / Android network accessibility (Indonesia target market):
- Conformance test key available (low spend cap, revocable)? (Yes / No):
- Blockers / open risks:
- Recommendation: (QUALIFY FOR MVP / DEFER TO P1 / REJECT)
```

---

## 3. Provider Adapter Contract Preview (Platform-Independent Domain Gate)

Before selecting two MVP finalists, verify each adapter can honestly populate MUSE NEXUS's **Unified Capability Registry**:
- `supportsStreaming: Boolean`
- `supportsToolCalling: Boolean`
- `supportsStructuredOutput: Boolean`
- `supportsVision: Boolean`
- `reportsExactTokenUsage: Boolean`
- `reportsQuotaRemaining: Boolean` (if `false`, UI **must** display `unknown`, never `0`)
- `authKind: API_KEY | OAUTH_PKCE | LOCAL_NO_AUTH | BROWSER_SESSION_RESTRICTED`
- `termsStatus: VERIFIED_ALLOWED | REVIEW_REQUIRED | UNSUPPORTED`
