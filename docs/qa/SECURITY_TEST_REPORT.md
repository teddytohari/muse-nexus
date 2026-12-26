# MUSE NEXUS — Security & Data Test Report (Batch 6)

- **Branch:** `dev/batch-6-qa-release`
- **Versi target:** `0.1.0-mvp` (`versionCode = 3`)

---

## 1. Pemisahan Jenis Bukti Pengujian (Jujur)

| Jenis | Arti | Status |
|---|---|---|
| **JVM Unit Tests** | Dijalankan di JVM Linux GitHub Actions memakai fake/MockWebServer | Dieksekusi di CI |
| **Robolectric Tests** | Dijalankan di JVM Linux dengan simulasi Android framework | Dieksekusi di CI |
| **Instrumented `androidTest`** | Memakai real Android Keystore & Android SQLite | **Hanya dikompilasi di CI (`COMPILE ONLY`) — belum dijalankan di device/emulator** |
| **Physical Device QA** | Xiaomi C65, Android 15, RAM 6 GB | **NOT RUN** |

---

## 2. Verifikasi Keamanan & Data

| Area Uji | Kelas Test / Bukti | Jenis | Catatan Fakta |
|---|---|---|---|
| Keystore create/read/update/isolate/delete/tamper/truncate | `AndroidKeystoreSecretVaultInstrumentedTest` | Instrumented (`androidTest`) | **COMPILE ONLY di CI**; runtime test menunggu Xiaomi C65 / emulator |
| AES-256-GCM round-trip, random IV, AAD isolation, wrong key, corrupt/truncated ciphertext | `AesGcmSecretVaultTest`, `VaultCipherEnvelopeTest` | JVM Unit | Diuji terhadap ciphertext/envelope nyata dengan `SecretKey` JVM 256-bit |
| Buffer `CharArray` wipe pada sukses & exception | `AesGcmSecretVaultTest`, `ProviderAndSettingsViewModelTest` | JVM Unit | Buffer dibersihkan (`\u0000`) pada blok `finally` |
| Invalidated key mapping (`VaultKeyInvalidatedException`) | `AesGcmSecretVaultTest` | JVM Unit | Subtype `VaultOperationException` tanpa membocorkan secret |
| Atomic vault write failure (`ATOMIC_MOVE` wajib, tanpa fallback non-atomic) | `FileVaultStorageAtomicTest` | JVM Unit | File lama tetap utuh saat move gagal/tidak didukung; temp file dibersihkan |
| Secret tidak masuk DB/backup/log/exception/export | `NexusDatabaseAndRepositoryTest`, `DataStoreAndExportTest`, `SettingsViewModel` | Robolectric & JVM | Export menghapus API key & `credentialRef`; import menolak field rahasia ter-normalisasi |
| `apikey=` (tanpa underscore) redaction & leading-zero IPv4 octal rejection | `SecurityPoliciesAndVaultTest` *(baru di Batch 6)* | JVM Unit | Menutup celah regex & ambiguitas IPv4 |
| Room FK `RESTRICT` integrity & atomic rollback | `NexusDatabaseAndRepositoryTest` (Robolectric), `NexusDatabaseInstrumentedTest` (`androidTest` compile-only) | Robolectric / Instrumented | Penghapusan provider yang masih direferensikan ditolak |
| `QUEUED` broadcast items saat startup recovery | `NexusDatabaseAndRepositoryTest` *(regression test baru)* | Robolectric | Memastikan item `QUEUED` ikut menjadi `INTERRUPTED` |
| Redirect lintas host & pencegahan bocornya Authorization/API key | `SafeRedirectAndHttpEngineTest` | JVM Unit (MockWebServer) | `followRedirects(false)`, `followSslRedirects(false)`, validasi host |
| Cancellation streaming & persistensi terminal | `ChatExecutionEngineTest`, `BroadcastExecutorTest`, `TaskChainExecutorTest` | JVM Unit | OkHttp `Call.cancel()` & status `PARTIAL_CANCELED` |
| Duplicate provider ID & collision-free SHA-256 Vault alias | `ProviderAndSettingsViewModelTest` *(regression test baru)* | JVM Unit | ID duplikat saat mode tambah baru ditolak; `my.openai` vs `my_openai` mendapat alias berbeda |
| Urutan aman `deleteProvider()` & `deleteKey()` | `ProviderViewModels.kt` | Code Review & Build | Operasi DB dijalankan lebih dulu sebelum `secretVault.delete()` sehingga error FK tidak memusnahkan API key |
| Android Backup & Extraction Rules (API 26–35) | `AndroidManifest.xml`, `xml/data_extraction_rules.xml`, `xml/backup_rules.xml` | Static / Build | `allowBackup="false"` + exclude seluruh domain `root/file/database/sharedpref` |

---

## 3. Temuan Keamanan & Perbaikan pada Batch 6

1. **CRITICAL — `deleteProvider()` menghapus API key sebelum cek FK Room** → Diperbaiki: `providerConfigRepository.delete()` dijalankan lebih dulu; `secretVault.delete()` hanya dijalankan jika DB delete sukses.
2. **CRITICAL — Tambah provider baru dengan ID sama menimpa `credentialRef = null`** → Diperbaiki: ditolak secara eksplisit saat `!isEditingExisting && existingCfg != null`.
3. **CRITICAL — `BroadcastDao.markInFlightItemsInterrupted()` membiarkan item `QUEUED`** → Diperbaiki: memasukkan `'QUEUED'` ke query recovery + regression test.
4. **IMPORTANT — Potensi tabrakan alias Vault untuk ID >32 karakter / beda tanda baca** → Diperbaiki: ditambahkan suffix hash SHA-256 8-hex + regression test.
5. **MINOR — `apikey=` tidak masuk `RedactionPolicy.QUERY_PARAM_REGEX`** → Diperbaiki + regression test.
6. **MINOR — `UrlSafetyPolicy` menerima nol di depan pada oktet IPv4** → Diperbaiki + regression test.

---

## 4. Batasan Keamanan yang Tetap Didokumentasikan

- Zeroization memori JVM/ART bersifat **best-effort** (`CharArray` dibersihkan segera, namun objek `String` imutabel di boundary OkHttp header atau Compose input field tidak dapat dijamin terhapus seketika dari heap GC).
- `ProviderEditorScreen` belum menyalakan `FLAG_SECURE` saat mengetik API key (catat di `KNOWN_LIMITATIONS.md`).
- `core-data/schemas/.../1.json` saat ini belum di-commit di Git (akan di-upload sebagai artifact CI `muse-nexus-room-schemas` untuk di-commit sebelum kenaikan schema v2).
- Real Android Keystore **belum diverifikasi di runtime fisik** (Xiaomi C65). Status: **NOT RUN**.
