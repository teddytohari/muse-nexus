# MUSE NEXUS — Stage 1 Starter Kit

**Project:** MUSE NEXUS  
**Stage:** 1 — Reverse Engineering & Pro Audit  
**Baseline APK:** MuseHub Android v3.7.0  
**Working mode:** Antigravity Mobile → Remote Agents + GitHub

## Purpose

This package starts Stage 1 with evidence-based APK inspection, competitor/source provenance, Pro feature test design, and an Antigravity Mobile workflow. It is an audit/specification package, not a modified APK and not a claim that dynamic tests have passed.

## Contents

- `audit/MUSEHUB_3.7.0_STATIC_AUDIT.md` — inspected APK facts and limitations.
- `audit/COMPETITOR_EVIDENCE_REGISTER.md` — six-product evidence and source/license guardrails.
- `testing/PRO_FEATURE_TEST_MATRIX.md` — Pro test cases, expected observations and pass criteria.
- `testing/BETA_FEATURE_TEST_MATRIX.md` — beta stabilization tests.
- `antigravity/MOBILE_WORKFLOW.md` — how to operate from Android.
- `antigravity/STAGE1_AGENT_PROMPT.md` — first prompt to paste into Antigravity.
- `project/DECISIONS.md` — ratified project constraints and open decisions.
- `project/STAGE1_EXIT_CRITERIA.md` — definition of done.

## Evidence labels

- **A — Artifact inspected:** APK ZIP, DEX strings, assets, bundled libraries.
- **B — Public source inspected:** public README/repository metadata.
- **C — Inference:** design implication to validate.
- **U — Unknown:** not verified yet.
- **Dynamic test:** must be performed on a running app/device; static strings are not proof of runtime behavior.

## Important legal and technical boundary

MuseHub's public release repository states that its source code is not published. Do not claim to patch the original source. MUSE NEXUS is a clean-room implementation unless a component's exact source, license, notices, dependency licenses, and APK-to-commit correspondence are verified. Do not copy proprietary assets, branding, credentials, cookies, or private code.

## First action

1. Create a private GitHub repository named `muse-nexus`.
2. Upload this folder's contents to the repository root.
3. Connect the repository in Antigravity Mobile using Remote Agents.
4. Paste `antigravity/STAGE1_AGENT_PROMPT.md` into a new run.
5. Require the agent to inspect existing docs, create an evidence ledger, and report gaps before changing application code.
