# S1-E2 — Key Vault, Cryptography & Secret Storage Audit

**Evidence class:** **A — Artifact inspected** (JADX `1.5.7` decompilation + `AndroidManifest.xml`).  
**Critical Question C:** *Apakah API Key Vault menggunakan Android Keystore dengan benar?*  
**Verdict:** **YES for core encryption primitive (`BankApiKey`, `KunciAman`, `VpnProxyActivity`)** — all three use `AndroidKeyStore` AES-256-GCM with fresh random IV per write and 128-bit GCM auth tag. **However**, gaps exist in **other** secret stores (`bridge-token.txt` and `preferensi.json` are plaintext), Keystore keys lack biometric/lockscreen binding (`setUserAuthenticationRequired`), and `BankApiKey` never deletes its Keystore alias when emptied.

---

## 1. Inventory of Every Cryptographic & Secret Storage Mechanism

| Store / Feature | Class & File | Storage Path | Encryption / KDF | IV / Salt / AAD | Atomic Write | Findings / Gaps |
|---|---|---|---|---|---|---|
| **API Key Vault** | `BankApiKey` | `filesDir/bank-api-key.json` | `AndroidKeyStore` **AES-256-GCM** (`NoPadding`, alias `musehub-bank-api-key`) | Keystore-generated fresh random IV per write; 128-bit tag; no AAD | **YES** (`.tmp` + `renameTo`) | Good primitive & fails closed on `muat()` error (`GALAT_SIMPAN`). Gaps: no `setUserAuthenticationRequired`, no `setUnlockedDeviceRequired`, alias not deleted when list becomes empty, `Math.random()` ID suffix, caller-supplied Pro boolean |
| **MCP Hub URL + Bearer Token** | `KunciAman` | `filesDir/mcp-hub-config.json` | `AndroidKeyStore` **AES-256-GCM** (`NoPadding`, alias `musehub-mcp-hub`) | Fresh random IV per write; 128-bit tag; no AAD | **NO** (direct `FileOutputStream`) | `hapus()` deletes both file **and** Keystore alias (good!). Gap: non-atomic write risks corruption on crash mid-save |
| **WireGuard Config & Proxy Creds** | `VpnProxyActivity` | `filesDir/<BERKAS>` | `AndroidKeyStore` **AES-256-GCM** (`NoPadding`, alias `ALIAS_KEYSTORE`) | Fresh random IV per write; 128-bit tag; no AAD | **NO** (direct `FileOutputStream`) | `hapusTersimpan()` deletes both file **and** Keystore alias (good!). Gap: non-atomic write; shared across processes without file locking |
| **Session Export (`.mhsesi`)** | `PindahSesi` | User-chosen URI (`DocumentFile` / SAF) | **`PBKDF2WithHmacSHA256`** (`ITERASI = 210,000`, 256-bit key) + **AES-256-GCM** | `SecureRandom` 16 B salt + 12 B IV; 128-bit tag; **`AAD = "MHSESI1"`** | Streaming via `ContentResolver` | **Strong crypto!** Clears `PBEKeySpec` password in `finally`; enforces `MIN_SANDI = 10`. Risk remains inherent: exported file is a **bearer session key** (`TM-04`) |
| **Pro License Key & Revocation State** | `Preferensi` | `filesDir/preferensi.json` | **PLAINTEXT JSON** | N/A | **NO** (direct `FileOutputStream`) | **MEDIUM:** `kunciLisensi`, `lisensiDicabutIds`, and entitlement flags stored unencrypted in app-private storage (not Keystore-protected or integrity-MAC'd) |
| **Pairing / Relay Device Token** | `Pairing` | `filesDir/bridge-token.txt` + `SharedPreferences("pairing")` | **PLAINTEXT** | N/A | **NO** (`Files.write`) | **MEDIUM–HIGH:** Bearer device token (`mhd1.*` or 24 B random token) is stored **unencrypted**, inconsistent with `BankApiKey`/`KunciAman` |
| **Auto Approve / Jobs / Chains / Schedules** | `AutoApprove`, `BroadcastJob`, `RantaiTugas`, `JadwalKirim`, `TransferSkill` | `filesDir/*.json` | **PLAINTEXT JSON** | N/A | `AutoApprove`, `BroadcastJob`, `RantaiTugas`, `TransferSkill`: **YES**; `JadwalKirim`: **NO** | Prompts/outputs & Auto Approve flags are unencrypted and unauthenticated against local tampering on rooted devices |
| **Settings Export** | `EksporImporKonfig` | User-chosen JSON | Unencrypted (non-secret allowlist) | N/A | N/A | **GOOD:** Strict allowlist exports only `roster` (`slot`, `nama`, `warna`, `pin`), UI `preferensi`, and `preset`; actively strips `KUNCI_SENSITIF` on import |

---

## 2. Additional Secret-Handling Observations

1. **Android Auto Backup:** `AndroidManifest.xml` sets **`android:allowBackup="false"`**, preventing cloud/ADB Auto Backup of `filesDir` (good!). Note: `data_extraction_rules.xml` is absent; verify Android 12+ device-to-device transfer exclusion in dynamic testing (`PRO-016`).
2. **Clipboard safety (`BankApiKeyActivity.salinKunci()`):** Sets `android.content.extra.IS_SENSITIVE = true` on Android 13+ (API 33+) so clipboard preview masks the copied API key — good practice! (No automatic clipboard clear timer observed.)
3. **Keystore invalidation / recovery:** In `BankApiKey.muat()`, any exception returns `null`, blocking new writes (`GALAT_SIMPAN`) rather than silently destroying stored keys (good defensive default, though no UI recovery/reset guidance is documented here).
4. **Pro gate enforcement:** `BankApiKey.bolehTambah(boolean z)` simply returns `z`; `BankApiKeyActivity` passes `Preferensi.proAktif()`.
5. **No `StrongBox` / `UserAuth`:** `KeyGenParameterSpec.Builder(alias, PURPOSE_ENCRYPT | PURPOSE_DECRYPT)` omits `setUserAuthenticationRequired(true)` and `setUnlockedDeviceRequired(true)`. That means keys can decrypt automatically in background while device is locked or without biometric confirmation (acceptable tradeoff for usability only if explicitly documented; MUSE NEXUS should consider optional biometric gate for Vault viewing/copying).

---

## 3. Recommendations for MUSE NEXUS

1. **Encrypt ALL bearer credentials uniformly** (API keys, OAuth tokens, MCP tokens, **and** pairing/relay device tokens) using Android Keystore AES-256-GCM (or Tink AEAD backed by Keystore), using **atomic writes** everywhere.
2. **Never leave long-lived pairing/device tokens in plaintext `bridge-token.txt`.**
3. **Add `data_extraction_rules.xml` + `backup_rules.xml`** alongside `allowBackup="false"` for explicit Android 12+ protection.
4. **Preserve strong KDF standards** (`PBKDF2WithHmacSHA256` >= 210k or `Argon2id`) + AAD for any user-password-encrypted export.
5. **Keep strict allowlist serialization** (like `EksporImporKonfig`) for settings exports.
6. **Add optional biometric lock + clipboard auto-clear timer** when users copy secrets from the Vault.
