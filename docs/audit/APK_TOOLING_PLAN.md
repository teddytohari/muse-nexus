# APK Static Tooling Plan — Reproducible Inspection

**Status:** Plan ready; **NO APK decoding commands have been run in this VM yet** because `MuseHub-Android-v3.7.0.apk` is not currently present in the workspace or `/home/antigravity/upload/`.  
**Rule reminder:** Never commit proprietary APKs, extracted proprietary assets, keys, cookies, or signing keystores to GitHub. Store raw artifacts and decoded outputs only in local scratch/ignored directories.

---

## 1. Verified Tool Availability in This VM (2026-12-25)

| Tool | Location | Exact Version | Available | Purpose |
|---|---|---|---|---|
| `aapt2` | `/opt/android-sdk/build-tools/35.0.0/aapt2` | `2.19-11948202` | **Yes** (not on default `PATH`) | Dump badging, `AndroidManifest.xml`, `resources.arsc`, permissions, SDK versions |
| `aapt` | `/opt/android-sdk/build-tools/35.0.0/aapt` | build-tools `35.0.0` | **Yes** (not on default `PATH`) | Legacy fallback dump |
| `apksigner` | `/opt/android-sdk/build-tools/35.0.0/apksigner` | `0.9` | **Yes** (not on default `PATH`) | Verify APK v1/v2/v3/v4 signature schemes & print cert metadata |
| `dexdump` | `/opt/android-sdk/build-tools/35.0.0/dexdump` | build-tools `35.0.0` | **Yes** (not on default `PATH`) | Dump DEX class/method/field headers & bytecode summaries |
| `zipalign` | `/opt/android-sdk/build-tools/35.0.0/zipalign` | build-tools `35.0.0` | **Yes** (not on default `PATH`) | Verify archive alignment |
| `adb` | `/opt/android-sdk/platform-tools/adb` | `1.0.41` (`37.0.1-15733141`) | **Yes** | Dynamic test capture (`logcat`, `dumpsys meminfo`, `dumpsys gfxinfo`) on paired device/emulator |
| `java` / `javac` / `keytool` | `/usr/bin/*` | OpenJDK `21.0.13.0.3` | **Yes** | Cert inspection, JVM tools |
| `python3` | `/opt/pyenv/shims/python3` | `3.12.16` | **Yes** | Deterministic JSON/ZIP/SHA-256 inventory scripts |
| `unzip` | `/usr/bin/unzip` | Info-ZIP `6.00` | **Yes** | Inspect APK ZIP entry table & extract isolated scratch copies |
| `sha256sum` | system | coreutils | **Yes** | Artifact integrity verification |
| `rg` / `jq` | system | preinstalled | **Yes** | Pattern scanning and JSON parsing |
| `jadx` | — | Pin e.g. `1.5.x` when installed | **No** | Optional readable decompilation for control-flow audit (clean-room study only; never copy code) |
| `apktool` | — | Pin e.g. `2.10.x` when installed | **No** | Optional decoded XML/resources/smali inspection |
| `baksmali` / `smali` | — | Pin version when installed | **No** | Optional DEX disassembly |
| `readelf` / `nm` / `llvm-objdump` | — | Check availability before native pass | Unchecked | Inspect `.so` SONAME, `NEEDED`, exported symbols, hardening flags (RELRO, NX, PIE, stack canary) |

---

## 2. Environment Setup (When APK Is Supplied)

```bash
export BT=/opt/android-sdk/build-tools/35.0.0
export APK="/path/to/MuseHub-Android-v3.7.0.apk"
export OUT="/tmp/musehub_370_audit"   # Outside repo — never commit extracted APK contents
mkdir -p "$OUT"
```

---

## 3. Reproducible Inspection Steps

### 3.1 Artifact Identity & Integrity Gate
```bash
sha256sum "$APK" | tee "$OUT/sha256.txt"
stat -c '%s %n' "$APK" | tee "$OUT/size.txt"
unzip -l "$APK" > "$OUT/zip_entries.txt"
```
**Expected check:** Confirm SHA-256 equals `1b9532c8c26e56424b94837666a408a2101db5b81d75262240ea1ce96f51694f` and entry count = 276 before running subsequent steps.

### 3.2 Signing Certificate Metadata
```bash
"$BT/apksigner" verify --verbose --print-certs "$APK" > "$OUT/signature.txt" 2>&1
```
**What to record (safe metadata only):**
- Signature schemes verified (`v1`, `v2`, `v3`, `v4`)
- Signer DN, validity dates, key algorithm & size
- SHA-256 certificate digest (confirms release vs debug cert claim in public README)

> Do **not** alter signatures, re-sign, or bypass license checks.

### 3.3 `AndroidManifest.xml` & Badging
```bash
"$BT/aapt2" dump badging "$APK" > "$OUT/badging.txt"
"$BT/aapt2" dump permissions "$APK" > "$OUT/permissions.txt"
"$BT/aapt2" dump xmltree "$APK" --file AndroidManifest.xml > "$OUT/manifest_tree.txt"
```
**What to extract into `EVIDENCE_LEDGER.md`:**
- `package` (`applicationId`), `versionCode`, `versionName`
- `minSdkVersion`, `targetSdkVersion`, `compileSdkVersion`
- All `uses-permission` entries (especially `INTERNET`, `RECORD_AUDIO`, `SCHEDULE_EXACT_ALARM`, `POST_NOTIFICATIONS`, `FOREGROUND_SERVICE*`, `QUERY_ALL_PACKAGES`, VPN/notification listener services)
- `android:allowBackup`, `android:fullBackupContent`, `android:dataExtractionRules` (critical for API Key Vault / session backup safety!)
- `android:usesCleartextTraffic`, `android:networkSecurityConfig`
- `android:debuggable`, `android:exported="true"` activities, services, receivers, providers (plus intent filters / deep links)
- `android:extractNativeLibs` and declared `VpnService` bindings

### 3.4 Resources (`resources.arsc`) & Network Security Config
```bash
"$BT/aapt2" dump resources "$APK" > "$OUT/resources_summary.txt"
"$BT/aapt2" dump configurations "$APK" > "$OUT/configurations.txt"
# If AndroidManifest references @xml/network_security_config:
"$BT/aapt2" dump xmltree "$APK" --file res/xml/network_security_config.xml > "$OUT/nsc.xmltree.txt"
```
**Focus checks:**
- Cleartext traffic allowances (`cleartextTrafficPermitted`)
- User-added CA trust overrides (`<certificates src="user"/>`)
- Pin-set declarations (note: absence ≠ broken, presence ≠ unbreakable)
- Disambiguate Free 3 vs Free 5 slot strings by inspecting exact string resource names/keys (`@string/...`) if stored in resources.

### 3.5 DEX Inventory & Class Separation
```bash
"$BT/dexdump" -f -d "$APK" > "$OUT/dex_full.txt"   # Large; keep in $OUT only
"$BT/dexdump" -f "$APK" | rg "Class descriptor" | sort -u > "$OUT/dex_classes.txt"
```
**App-owned vs bundled libraries classification (Python post-process):**
- Group class descriptors by package prefix (e.g., `Lid/gegevision/musehub/` vs `Landroidx/`, `Lkotlin/`, `Lkotlinx/`, `Lokhttp3/`, `Lcom/wireguard/`, `Lcom/google/`).
- Count classes per package prefix and publish **counts + dependency list only** (no proprietary source reproduction).
- Optional (if `jadx` is later installed): audit control flow only for security questions (WebView isolation, Keystore/cipher usage, export archive contents, Auto Approve scope, license check surface, MCP/pairing token generation). Never copy proprietary logic or bypass licensing.

### 3.6 Native Libraries & Asset Provenance Inventory
```bash
unzip -Z1 "$APK" 'lib/*' | sort > "$OUT/native_libs.txt"
unzip -Z1 "$APK" 'assets/*' | sort > "$OUT/assets_list.txt"
# Extract native libs + metadata JSON ONLY to $OUT for inspection:
unzip -o "$APK" 'lib/*' 'META-INF/*' 'assets/katalog-skill.json' -d "$OUT/extracted"
sha256sum "$OUT"/extracted/lib/*/*.so > "$OUT/native_sha256.txt"
```
**Checks:**
- Verify `katalog-skill.json` total count (213), category distribution, and unique fields (no external script URLs or suspicious executable instructions).
- Check `META-INF/*.properties` / `*.version` / `DEPENDENCIES` for bundled open-source dependency versions and license notices.
- Inspect native `.so` binaries for architecture (`arm64-v8a`, `x86_64`), size, SHA-256, and (if `readelf`/`llvm-readobj` available) `NEEDED`, `RUNPATH`, RELRO, NX, stack canary.

### 3.7 Dynamic Static-vs-Runtime Bridge (Paired Device Only)
When a clean test device/emulator is paired via `adb`:
- `adb shell dumpsys package id.gegevision.musehub` (after verifying exact package name from step 3.3)
- `adb shell dumpsys meminfo <pkg>` during idle, 1 active account, 3 active accounts, max Free accounts
- `adb logcat --pid=$(adb shell pidof -s <pkg>)` (sanitize before saving — strip tokens, cookies, API keys, emails)

---

## 4. What Can Safely Be Committed to GitHub

| Allowed in `docs/audit/` | **Prohibited** in GitHub |
|---|---|
| SHA-256 hashes, file sizes, entry counts | Raw `.apk` or `.so` binaries |
| Decoded summary tables (SDK versions, permission names, exported component counts, library prefixes) | Proprietary decompiled Java/Kotlin/Smali source dumps |
| Sanitized string-resource IDs resolving inconsistencies (e.g. Free 3 vs 5 key name) | Real API keys, session cookies, tokens, license keys, signing keys |
| Dependency/SBOM version lists and license SPDX findings | Raw `assets/skill-isi/` proprietary skill contents |

---

## 5. Execution Status Log

| Step | Status | Timestamp | Notes |
|---|---|---|---|
| 3.1 Identity & Hash | **NOT RUN** | — | Waiting for `MuseHub-Android-v3.7.0.apk` artifact |
| 3.2 Signing verify | **NOT RUN** | — | Same |
| 3.3 Manifest & Badging | **NOT RUN** | — | Same |
| 3.4 Resources & NSC | **NOT RUN** | — | Same |
| 3.5 DEX Inventory | **NOT RUN** | — | Same |
| 3.6 Native & Assets | **NOT RUN** | — | Same |
| 3.7 Dynamic adb pass | **NOT RUN** | — | Waiting for APK + test device/emulator + test accounts |
