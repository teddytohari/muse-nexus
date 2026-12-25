# S1-E2 — JADX DEX Decompilation Report (`MuseHub-Android-v3.7.0.apk`)

**Executed:** 2026-12-25 (UTC)  
**Branch:** `stage1/reverse-engineering-audit`  
**Evidence class:** **A — Artifact inspected (static code & Dalvik bytecode)**  
**Dynamic verification:** **NOT RUN** (static evidence ≠ proof of runtime behavior).

---

## 1. Input Artifact & Integrity

| Field | Value |
|---|---|
| APK path (outside repo) | `/tmp/musehub-audit/MuseHub-Android-v3.7.0.apk` |
| Size | `9,812,173` bytes |
| SHA-256 | `1b9532c8c26e56424b94837666a408a2101db5b81d75262240ea1ce96f51694f` |
| APK modified? | **No** (read-only input) |

---

## 2. JADX Installation & Run Metadata

| Field | Value |
|---|---|
| Tool | JADX CLI (official GitHub release `skylot/jadx`) |
| Version | **`1.5.7`** (published `2026-11-18T20:44:35Z`) |
| Install method | `gh release download v1.5.7 --repo skylot/jadx --pattern 'jadx-1.5.7.zip' --dir /tmp/musehub-tools` → unpacked to `/tmp/musehub-tools/jadx` |
| Runtime | OpenJDK `21.0.13.0.3` |
| Command | `/tmp/musehub-tools/jadx/bin/jadx --no-res -j 4 -d /tmp/musehub-audit/jadx-out /tmp/musehub-audit/MuseHub-Android-v3.7.0.apk` |
| Deobfuscation flag | **Disabled** (preserves exact original class and method names) |
| Output directory (temp, NOT committed) | `/tmp/musehub-audit/jadx-out` |
| Exit code | **`0`** |
| Warnings / errors in `jadx.log` | **`0`** |

---

## 3. Decompilation Output Summary

| Metric | Value |
|---|---|
| Total `.java` files across all packages | **`319`** |
| Top-level `.java` files in `id.gegevision.musehub` | **`105`** |
| Total lines in `id/gegevision/musehub/*.java` | **`43,310`** |
| Obfuscation status | **Unobfuscated** (clear Indonesian class, method, field, and constant names) |
| Largest app classes | `MainActivity` (3,018 LOC), `VpnProxyActivity` (2,545), `Tema` (2,051), `PengaturanActivity` (2,036), `RuangActivity` (1,961), `AccountRuntime` (1,753), `AccountActivity` (1,697), `AiLainActivity` (1,058), `RuangAkunActivity` (1,034), `RuangObrolan` (1,030), `SesiActivity` (1,001), `VpnProxy` (966) |

---

## 4. Bytecode Verification Against JADX Decompiler Artifacts

Because JADX can occasionally mis-render `try/catch/finally` duplication, critical control-flow conclusions were cross-checked directly against Dalvik bytecode via `/opt/android-sdk/build-tools/35.0.0/dexdump -d`:

1. **`MesinVpn$2.run()` (`matikan()`):** JADX rendered the `finally { sibuk = false; kabari(); }` block nested inside `catch (Throwable)`. **Bytecode check (`082b3a: goto 0026`) confirmed this was a JADX artifact** — both normal and exception paths reset `sibuk = false` and invoke `kabari()`. **No bug reported.**
2. **`Preferensi$1.run()` (`segarkanDicabut()`):** JADX rendered an early `return` after `revoked` HTTP 200 parsing before calling `URL_CEK` or resetting `segarkanDicabutJalan`. **Bytecode check (`09338c` → `0933c4` → `0934e4` / `093504`) confirmed this was also a JADX `try/finally` rendering artifact** — `disconnect()` runs, execution proceeds to `Lisensi.verifikasi()` and `URL_CEK`, and `segarkanDicabutJalan` is reset to `false` via `Preferensi.access$002(false)`. **No bug reported.**

---

## 5. Hygiene & Compliance

- Zero decompiled `.java` files, proprietary code snippets, APKs, `.so`, or `.dex` artifacts were copied into the repository.
- Zero credentials, API keys, cookies, or license tokens were written to Git.
- Starter kit files remain completely untouched.
- Companion S1-E2 deliverables:
  - [PRO_FEATURE_IMPLEMENTATION_MAP.md](PRO_FEATURE_IMPLEMENTATION_MAP.md)
  - [BETA_IMPLEMENTATION_AUDIT.md](BETA_IMPLEMENTATION_AUDIT.md)
  - [WEBVIEW_BRIDGE_SECURITY_AUDIT.md](../security/WEBVIEW_BRIDGE_SECURITY_AUDIT.md)
  - [ACCOUNT_ISOLATION_AUDIT.md](../security/ACCOUNT_ISOLATION_AUDIT.md)
  - [KEY_VAULT_IMPLEMENTATION_AUDIT.md](../security/KEY_VAULT_IMPLEMENTATION_AUDIT.md)
