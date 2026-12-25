# MuseHub 3.7.0 — Beta Stabilization Matrix

**Static beta labels found:** VPN, Voice Notes, Calls, Other AIs, Pairing, MCP Hub.  
**Execution status:** Not yet run.

| ID | Feature | Main tests | Release gate |
|---|---|---|---|
| BETA-001 | Other AIs | Provider auth, API-key validation, streaming, cancellation, provider errors, usage/billing disclosure, rate limits | At least one supported API provider works end-to-end; failures are explicit; web-login-only path is not misrepresented as API chat |
| BETA-002 | MCP Hub | Endpoint validation, TLS, auth, tool discovery, schema validation, per-tool grant, timeout, server unavailable, revoke | No tool callable without explicit scoped grant; server/key secrets are redacted; unsupported MCP capabilities clearly labelled |
| BETA-003 | Pairing & Groups | Pairing code entropy, expiry, one-time use, token storage, replay, revocation, wrong device, reconnect | Pairing is authenticated, expiring, revocable and does not transfer account login unexpectedly |
| BETA-004 | VPN | Valid/invalid config, connect/disconnect, DNS/IP check, tunnel loss, reconnect, app restart, battery | Real tunnel confirmed; leak tests pass; failure behavior is documented and fail-closed where promised |
| BETA-005 | Voice Notes | Permission denial, recording, pause/stop, playback, backgrounding, interruption, deletion, storage limit | No silent recording; clear permission and storage behavior; audio is deleted when user requests |
| BETA-006 | Calls | Verify whether feature is local-only or connected to an actual provider voice endpoint; test microphone/audio routing | Do not advertise as Muse voice call until an actual supported audio path exists; otherwise relabel as local audio room or disable |

## Global beta rules

- Show BETA status and a concise limitation notice.
- Never show success until the underlying operation confirms success.
- All long-running actions need cancel/timeout/retry behavior.
- No secret or session token in logs, screenshots or exports.
- Provide an error reason and recovery instruction.
- Preserve data on process death or clearly state that an operation is not durable.
- Keep risky permissions opt-in and scoped.
