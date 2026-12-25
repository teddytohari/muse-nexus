# MUSE NEXUS — Security Architecture

**Versi:** 1.0 (Stage 2 Draft)  
**Prinsip Utama:** *Secure by Design*, *Least Privilege*, *Defense in Depth*, *Zero Secrets in Logs/Exports/Git*.

---

## 1. Aset Kritis & Permukaan Serangan (Attack Surface)

| Aset | Risiko Utama | Mitigasi MVP |
|---|---|---|
| **API Key Provider (BYOK)** | Kebocoran lewat plaintext storage, log, crash report, export JSON, backup cloud Android, atau redirect HTTP lintas domain. | Android Keystore AES-256-GCM vault, redaction interceptor, pengecualian Auto Backup, non-secret export, block cross-origin auth redirect. |
| **Riwayat Percakapan & Output Agent** | Paparan lokal jika HP dipinjam, atau prompt injection dari teks eksternal/output step sebelumnya. | Sandbox private app storage; P1 menambah `BiometricPrompt` app lock & opsi enkripsi backup. |
| **Endpoint Custom / Gateway / Ollama** | SSRF lokal tak sengaja, *man-in-the-middle* via HTTP cleartext di jaringan publik. | Wajib HTTPS secara default; HTTP cleartext **diblokir** kecuali flag `allowCleartextLocal = true` dan host tervalidasi sebagai `localhost`/RFC1918 LAN. |
| **Skill / Prompt / MCP (P1/P2)** | Supply-chain attack, prompt injection, eksekusi tool tanpa izin. | Seluruh konten `SKILL.md` / respons MCP diperlakukan sebagai **untrusted data**; tidak ada eksekusi kode; MCP P2 wajib per-tool scoped grant & expiry. |
| **Sesi Browser / Cookie (Jika Ada di P2)** | Pencurian sesi (*bearer credential*), kebocoran lintas-akun, pelanggaran ToS. | **Tidak ada WebView login / cookie import di MVP.** |

---

## 2. Penyimpanan API Key (`SecretVault` di `:core-security`)

- **Key Management:** Gunakan **Android Keystore System** (`KeyGenParameterSpec`, `AES/GCM/NoPadding`, `256-bit`, `PURPOSE_ENCRYPT | PURPOSE_DECRYPT`, randomized IV per enkripsi).
- **Storage Format:** Simpan ciphertext + IV + versi format di file privat internal (`noBackupFilesDir/vault/`) — **bukan** di SQLite, **bukan** di `SharedPreferences` biasa, dan **bukan** di external storage.
- **Note Deprecated Library:** Hindari ketergantungan pada API `androidx.security:security-crypto` (`EncryptedSharedPreferences`) yang telah dideprecate; gunakan integrasi Keystore AES-GCM langsung yang transparan, kecil, dan dapat diuji dengan baik.
- **Exposure Minimization:**
  - `SecretVault.getFingerprint(ref)` hanya mengembalikan suffix pendek (mis. `••••a1b2`).
  - `SecretVault.withSecret(ref) { secret: CharArray -> ... }` membatasi masa hidup secret hanya selama eksekusi request tunggal; implementasi wajib membersihkan buffer sementara (`fill('\u0000')`) di blok `finally` (dengan catatan *best-effort*, bukan jaminan zeroization sempurna terhadap seluruh salinan memori JVM).
  - Field input API key di Compose memakai `PasswordVisualTransformation` dengan tombol *show/hide* sementara yang otomatis tertutup saat berpindah layar.
- **Android Backup Exclusion:** Konfigurasikan `android:allowBackup="false"` (atau aturan `data_extraction_rules.xml` & `backup_rules.xml` eksplisit yang mengecualikan `noBackupFilesDir` dan `databases/`) agar secret dan riwayat sensitif tidak terunggah otomatis ke backup cloud OS.
- **Deletion:** Penghapusan API key menghapus entry ciphertext dari `noBackupFilesDir` dan melepaskan `credentialRef` dari `provider_configs` secara atomik.

---

## 3. Keamanan Jaringan & HTTP Hygiene

- **Network Security Config (`network_security_config.xml`):** `cleartextTrafficPermitted="false"` secara global.
- **Cleartext Local Opt-In (untuk Ollama P1):** Validator host eksplisit memverifikasi apakah URL adalah IP loopback (`127.0.0.1`), emulator/LAN RFC1918 (`10.x`, `172.16-31.x`, `192.168.x`), atau `.local`; **tetap tolak** HTTP cleartext ke domain publik.
- **TLS Certificate Validation:** Dilarang memasang `TrustAllManager` atau menonaktifkan `HostnameVerifier` di kondisi apa pun.
- **Redirect Safety:** OkHttp dikonfigurasi `followRedirects(false)` / `followSslRedirects(false)` pada request ber-autentikasi (atau custom interceptor yang menghapus seluruh header auth saat origin berubah) untuk mencegah pencurian API key lewat `302`.
- **Timeout Eksplisit:** Connect timeout `15 dtk`, write timeout `30 dtk`, read timeout terkonfigurasi (`60 dtk` untuk streaming idle timeout) agar koneksi menggantung tidak membocorkan socket/baterai.

---

## 4. Redaction & Logging Without Secrets

`RedactingLogger` di `:core-security` / `:core-domain` wajib menyaring setiap string sebelum masuk ke:
- Logcat (hanya aktif di debug build; level verbose/body network dimatikan di release).
- `execution_events` di database lokal.
- `NormalizedProviderError.sanitizedMessage` yang tampil di UI.
- Output export log diagnostik.

**Pola Redaksi Wajib:**
- Nilai aktual secret yang sedang aktif di request (`exact string replacement` → `[REDACTED]`).
- Header sensitif: `Authorization`, `x-api-key`, `x-goog-api-key`, `Cookie`, `Set-Cookie`, `Proxy-Authorization`.
- Query parameter sensitif (jika ada API yang memaksa): `key=`, `api_key=`, `token=`, `access_token=`.
- Pola token umum: `sk-...`, `AIza...`, `sk-ant-...`, `sk-or-...`.

---

## 5. Kebijakan Izin, Auto Approve, & Prompt Injection

- **MVP Policy:**
  - Tidak ada fitur Auto Approve aktif di MVP.
  - Pengiriman **Broadcast** ke `> 3` agent atau **Task Chain** yang terdeteksi melebihi batas `maxHandoffChars` selalu meminta konfirmasi manual pengguna.
  - Tidak ada eksekusi kode, shell, file sistem eksternal, atau tool MCP di MVP.
- **P1/P2 Guardrails:**
  - Auto Approve hanya boleh ditambahkan sebagai aturan granular per-aksi (mis. *lewati dialog konfirmasi kirim Broadcast untuk grup lokal tertentu*), **OFF by default**, dan wajib mencatat baris audit (`who/rule`, `what`, `when`, `target`).
  - Konten dari `SKILL.md` (P1) wajib disimpan dengan metadata `source`, `sha256`, `trustLevel = UNVERIFIED | REVIEWED`, dan dipisahkan dengan delimiter instruksi yang jelas saat dimasukkan ke prompt.
  - Output satu agent dalam `TaskChain` dianggap **data tak tepercaya** (bisa memuat prompt injection dari teks web/input); UI menampilkan *handoff preview* bila diperlukan dan membatasi panjang payload.

---

## 6. Keamanan Export / Import & Supply Chain Repo

- **Export Pengaturan (MVP):** Hanya berisi data non-secret (`providers` tanpa key, `agents`, `presets`, `taskChainTemplates`). Wajib memiliki test otomatis yang memverifikasi string API key uji **tidak pernah** muncul dalam output JSON.
- **Export Percakapan:** Pengguna dapat mengekspor teks percakapan ke Markdown/JSON melalui *Storage Access Framework (SAF)* (`CreateDocument`), tanpa meminta izin `MANAGE_EXTERNAL_STORAGE`.
- **Repository Hygiene (CI):**
  - `.gitignore` mengecualikan `*.jks`, `*.keystore`, `local.properties`, `*.env`, `*.apk` produksi, dan file export pengujian.
  - Secret scanner (mis. regex/gitleaks ringan) dijalankan sebelum commit dan di CI.
- **No Unlicensed Code Reuse:** Tidak ada penyalinan kode dari repositori kompetitor tanpa verifikasi lisensi, notice, dan audit dependensi sesuai [COMPETITOR_EVIDENCE_REGISTER.md](../../audit/COMPETITOR_EVIDENCE_REGISTER.md).

---

## 7. Daftar Risiko Keamanan Tersisa (Untuk Dipantau di P1/P2)

1. Perangkat Android yang di-root / malware dengan akses root tetap dapat membaca proses memori saat request berlangsung.
2. Pengguna menempelkan data rahasia sendiri ke dalam prompt chat (tidak bisa dicegah penuh, mitigasi: beri peringatan singkat saat setup provider bahwa prompt dikirim ke API eksternal).
3. Jika pengguna memakai gateway pihak ketiga (mis. OpenRouter, Vikey, LiteLLM publik), data prompt tunduk pada kebijakan privasi gateway tersebut.
4. Kehilangan akses perangkat tanpa backup terenkripsi berarti riwayat lokal hilang (sesuai desain *local-first* MVP; backup terenkripsi opt-in dijadwalkan di P1).
