# MUSE NEXUS — Testing Strategy & Quality Control

**Versi:** 1.0 (Stage 2 Draft)  
**Prinsip:** Test-Driven Development (`test-driven-development`), Verifikasi Berbasis Bukti (`verification-before-completion`), Pemisahan Jelas antara *Test Fake* (`src/test`) dan Kode Produksi (`src/main`).

---

## 1. Piramida & Track Pengujian

| Track | Lingkungan Eksekusi | Cakupan | Status |
|---|---|---|---|
| **1. Unit Test (JVM)** | Remote Agent (`gradle test`) | `:core-domain` (state machine, handoff truncation, idempotency, redaction policy, capability resolver), `:core-runtime` (concurrency semaphore, `onTrimMemory` throttling, startup recovery). | Wajib di setiap batch |
| **2. Provider Conformance Test (Mock HTTP)** | Remote Agent (`MockWebServer`) | `:provider-adapters` — seluruh 8 kontrak wajib di [PROVIDER_ADAPTER_CONTRACT.md](PROVIDER_ADAPTER_CONTRACT.md#6-conformance-test-contract-wajib-sebelum-adapter-dinyatakan-done). **Fake server hanya berada di `src/test`.** | Wajib per adapter |
| **3. Data, Security & Migration Test** | Remote Agent (Robolectric / JVM / Room test helper) | Skema Room & migrasi, validasi export/import JSON non-secret, `RedactingLogger` (verifikasi 0 kebocoran key), validator cleartext host, penanganan null `UsageSource`. | Wajib di Batch 2+ |
| **4. Static & Build Checks** | Remote Agent | `compileDebugKotlin`, `lintDebug`, `assembleDebug`, `assembleRelease` (R8 check), secret scan, cek ukuran APK release. | Wajib sebelum commit/merge |
| **5. Live Provider Smoke Test** | Pengguna / lingkungan dengan *disposable test key* | Koneksi nyata, streaming nyata, stop/cancel, token usage (bila dikirim), error 401 menggunakan key palsu. | Wajib sebelum adapter berstatus `VERIFIED` |
| **6. Manual Android RAM 6 GB Test** | HP fisik pengguna | Cold start, scroll/streaming smoothness, background/resume, *force-stop* mid-Broadcast & mid-Task Chain, mode pesawat/jaringan buruk, font scaling & dark mode. | Wajib sebelum rilis `v0.1.0-mvp` |

---

## 2. Skenario Wajib (Menjawab Risiko Stage 1)

Mengacu pada kelemahan yang dicatat di [MUSEHUB_3.7.0_STATIC_AUDIT.md](../../audit/MUSEHUB_3.7.0_STATIC_AUDIT.md) dan [COMPETITOR_EVIDENCE_REGISTER.md](../../audit/COMPETITOR_EVIDENCE_REGISTER.md):

| ID Uji | Skenario | Expected Result |
|---|---|---|
| **TEST-SEC-01** | Masukkan API key uji → picu 401/500/timeout → periksa `sanitizedMessage`, DB `execution_events`, dan log debug. | String key uji **0 kali** muncul di seluruh output. |
| **TEST-SEC-02** | Export pengaturan JSON setelah menyimpan 2 API key → pindai isi file. | Tidak ada key/credentialRef rahasia; file ditandai `excluded: ["apiKeys", ...]`. |
| **TEST-SEC-03** | Server mock mengembalikan `302 Redirect` ke host lain pada endpoint ber-API key. | API key **tidak** dikirim ke host tujuan redirect. |
| **TEST-SEC-04** | Konfigurasi `http://public-example.com/v1` (non-LAN) dengan `allowCleartextLocal = true`. | Ditolak oleh validator host. |
| **TEST-RUN-01** | Broadcast 3 agent: Agent 1 sukses, Agent 2 gagal `429`, Agent 3 lambat lalu dibatalkan. | Hasil Agent 1 tetap tersimpan utuh; Agent 2 menampilkan `RATE_LIMITED` + retry hint; Agent 3 berstatus `CANCELED` (partial ditandai incomplete). |
| **TEST-RUN-02** | Force-stop/kill app saat `Broadcast` atau `TaskChain` sedang `RUNNING`/`STREAMING`. | Saat app dibuka kembali, run berubah ke `INTERRUPTED`; **tidak** ada auto-retry duplikat; tombol retry manual tersedia. |
| **TEST-RUN-03** | Output Step 1 pada `TaskChain` lebih panjang dari `maxHandoffChars`. | Chain berhenti di `AWAITING_TRUNCATION_APPROVAL`; Step 2 tidak dijalankan sebelum persetujuan eksplisit. |
| **TEST-RUN-04** | Step 2 pada `TaskChain` gagal (`500`). | Step 3 tidak berjalan; user dapat mengulang Step 2 tanpa mengulang Step 1. |
| **TEST-MET-01** | Adapter menerima stream tanpa field `usage`. | DB menyimpan `NULL` + `UsageSource.UNAVAILABLE`; UI menampilkan `N/A` (bukan `0`). |
| **TEST-RES-01** | Simulasi `onTrimMemory(TRIM_MEMORY_RUNNING_LOW)` saat Broadcast berjalan. | `ResourceBudgetScheduler` menurunkan batas konkurensi ke `1` untuk item antrean berikutnya tanpa crash. |
| **TEST-MEM-01** | Uji manual HP RAM 6 GB: 5× chat streaming panjang + 1× Broadcast 3 agent + 1× Task Chain 3 step. | Tidak ada ANR, tidak ada OOM crash, UI tetap responsif, perkiraan RAM & waktu startup dicatat jujur. |

---

## 3. Kebijakan Lingkungan Pengujian (Tanpa Asumsi ADB/Emulator)

- **Di Remote Agent:** Fokus pada pengujian otomatis JVM (`gradle test`), `MockWebServer`, Robolectric (bila ringan), `lint`, R8 release build, dan audit diff. **Jangan** mengklaim UI visual/runtime HP fisik sudah teruji jika hanya lulus JVM test.
- **Di HP Fisik Pengguna (Android RAM 6 GB):** Skenario bertanda **Manual Android** dijalankan oleh pengguna dengan APK hasil build CI/Remote Agent dan dilaporkan menggunakan checklist bukti (versi APK/commit, model HP, versi Android, langkah, hasil aktual, screenshot jika ada).
- **Skill Pengujian yang Tersedia:** `test-driven-development`, `verification-before-completion`, `systematic-debugging`, `requesting-code-review`. (Catatan: `rea-bug-fix` dan `rea-ci-tests-audit` **belum terpasang** di repository `antigravity-skills` saat pemeriksaan ini.)

---

## 4. Format Laporan Bug Wajib (Sesuai Master Directive §7)

Seluruh bug yang ditemukan selama implementasi atau pengujian dicatat pada `docs/bugs/` (atau laporan batch) dengan kolom wajib:

```markdown
- **Bug ID:** MN-BUG-001
- **Modul:** (mis. `:provider-adapters` / `:app-android`)
- **Severity:** Critical / High / Medium / Low
- **Environment:** (commit SHA, Remote Agent / model HP Android, OS version)
- **Steps to reproduce:**
  1. ...
- **Expected result:**
- **Actual result:**
- **Error/log:** (tersanitasi — tanpa API key/secret!)
- **Root cause:** (tulis `UNKNOWN` bila belum terbukti; jangan mengarang)
- **Fix applied:**
- **Regression test:** (nama test + hasil)
- **Verification result:** (build + test output setelah fix)
```

---

## 5. Gate Penyelesaian Modul (Definition of Done)

Sebelum sebuah modul dinyatakan `DONE` (selain itu wajib `PARTIAL` atau `BLOCKED`):
- [ ] Acceptance criteria modul terpenuhi.
- [ ] Build debug (dan release jika menyentuh config/R8) lulus.
- [ ] Unit/conformance/regression test relevan lulus dengan bukti output nyata.
- [ ] Tidak ada bug `Critical` atau `High` terbuka.
- [ ] Zero secrets di repo, log, maupun export.
- [ ] Dokumentasi terkait diperbarui.
- [ ] Diff diperiksa & commit dibuat pada branch development yang benar.
