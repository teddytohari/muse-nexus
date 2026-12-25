# Antigravity Mobile Workflow — Android-first development

## What mobile can do

Use Antigravity Mobile's Remote Agents to connect a GitHub repository, start cloud agent runs, attach files, review diffs, inspect supported previews, answer agent questions and approve actions. The agent runs in a managed cloud environment; the phone is the control surface.

Use Remote Control only when a workstation/CLI host is available and paired. It is useful for local Android SDK/Gradle builds, emulator tests and access to a local checkout.

## Setup

1. Install/update Google Antigravity from Google Play. Official docs currently specify Android 14+.
2. Sign in with the Google account used for the project.
3. Enable notifications so approvals and finished runs are visible.
4. Create a **private** GitHub repository named `muse-nexus`.
5. Upload the contents of this Stage 1 kit to the repository root.
6. In Antigravity Mobile, start a Remote run, choose GitHub as the project source, authorize GitHub and select `muse-nexus` and the default branch.
7. Attach `MUSE_NEXUS_STAGE1.zip` to the run (the official mobile guide allows up to 10 attachments, up to 8 MiB each), then paste `STAGE1_AGENT_PROMPT.md`. If you uploaded the extracted files to GitHub already, the attachment is optional.
8. Use Request Review / approval-oriented permissions for initial work; do not grant unrestricted execution.
9. Review every diff before merging. Require tests and a written evidence report.

## Recommended repo structure after agent setup

```text
muse-nexus/
  README.md
  docs/
    audit/
    product/
    architecture/
    security/
    testing/
    decisions/
  app-android/
  core-domain/
  provider-adapters/
  tools/
  .github/
```

Do not ask the agent to scaffold a large Android app before Stage 1 exit criteria are satisfied. During Stage 1 it may add audit tooling/scripts and documentation, but must not modify or redistribute the MuseHub APK.

## Mobile-only limitations

- Antigravity Mobile is an agent dashboard, not a full desktop Android Studio replacement.
- Remote Agents can work in a cloud repository environment, but availability of Android SDK, emulator, hardware acceleration and signing tools must be checked in that environment.
- For reliable emulator and physical-device tests, pair a supported desktop/CLI host using Remote Control.
- Do not put signing keys, production API keys, cookies, license keys or private session exports in GitHub.
- Keep the repository private until ownership, licenses and release strategy are settled.

## Daily loop

1. Open the project run from phone.
2. Ask the agent for a short plan and files it intends to change.
3. Approve only the scoped task.
4. Inspect the diff and test output.
5. Ask for unresolved questions and evidence links.
6. Merge only after review and a clean test result.
