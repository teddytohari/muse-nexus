# MUSE NEXUS — Batch 6 QA Plan (`v0.1.0-mvp`)

- **Branch:** `dev/batch-6-qa-release`
- **Baseline:** `dev/batch-5-android-ui` @ `945dfddc2cd789fefe6508c7c58679d0f22f8bb7` (CI `51915502345` — SUCCESS, 172 test lulus)
- **Target perangkat:** Xiaomi C65, Android 15 (API 35), RAM 6 GB
- **Lingkungan eksekusi:** Antigravity Remote Agent (Linux VM + GitHub Actions CI). Remote Agent **tidak** memiliki akses ADB, emulator, perangkat fisik, maupun API key produksi pengguna.

---

## 1. Tujuan & Batas Kejujuran

Dokumen ini membedakan secara tegas:
1. **Verified Fact:** hasil yang benar-benar dieksekusi dan dibuktikan di JVM/Robolectric/CI.
2. **Compile-Only:** test `androidTest` yang dikompilasi di CI tetapi **belum** dieksekusi di runtime Android.
3. **Target:** kriteria sasaran pra-rilis.
4. **NOT RUN / BLOCKED:** pengujian yang membutuhkan perangkat fisik atau API key pengguna.

Tidak ada fitur P1/P2 baru yang ditambahkan pada Batch 6. Fokus penuh pada audit, perbaikan bug terbukti, penguatan regression test, verifikasi build release R8, dan kesiapan pengujian perangkat fisik.

---

## 2. Cakupan Phase A–G

| Phase | Fokus | Metode | Status |
|---|---|---|---|
| A | QA Audit 6 modul (`core-domain`, `core-security`, `core-data`, `provider-adapters`, `core-runtime`, `app-android`) | Audit kode statis & read-only review independen | DONE |
| B | Penguatan regression test keamanan, data, & runtime | JVM unit test, Robolectric, dan `androidTest` (compile-only di CI) | DONE |
| C | Verifikasi live provider OpenAI & Gemini | Prosedur manual pengguna via UI (tanpa secret di Git/chat) | **LIVE TEST NOT RUN** |
| D | Pengujian fisik di Xiaomi C65 (Android 15, RAM 6 GB) | Checklist manual 12 skenario | **NOT RUN (menunggu pengguna)** |
| E | Pengukuran performa & stabilitas | Target & prosedur pengukuran di perangkat nyata | **NOT RUN (menunggu pengguna)** |
| F | Perbaikan bug terbukti + regression test | Fix minimal terarah + verifikasi CI penuh | DONE |
| G | Persiapan rilis `v0.1.0-mvp` | Icon adaptif, backup rules, ProGuard/R8, `assembleRelease` & `bundleRelease`, dokumentasi | DONE (unsigned release) |

---

## 3. Matriks Kategori Pengujian

| Kategori | Lingkup | Lokasi | Dieksekusi di CI? |
|---|---|---|---|
| **JVM Unit Tests** | Domain policies, StateMachine, HandoffBuilder, Vault crypto/atomic storage, OkHttp/SSE/MockWebServer, Runtime Chat/Broadcast/TaskChain/Recovery, ViewModels | `*/src/test/` (tanpa Robolectric) | YA |
| **Robolectric Tests** | Room SQLite (`NexusDatabase`), DataStore, Export/Import non-secret, Compose UI (`SCR-01..SCR-12`, locale ID & EN) | `core-data/src/test/`, `app-android/src/testDebug/` | YA |
| **Instrumented `androidTest`** | Real Android Keystore AES-256-GCM & Room Android SQLite FK/export | `core-security/src/androidTest/`, `core-data/src/androidTest/` | **COMPILE ONLY** (`compileDebugAndroidTestKotlin`) |
| **Physical Device Tests** | Xiaomi C65, Android 15, RAM 6 GB | Checklist manual (`DEVICE_TEST_CHECKLIST.md`) | **NOT RUN** |
| **Live Provider API Tests** | OpenAI GPT & Google Gemini dengan key pengguna | Prosedur manual (`PROVIDER_LIVE_TEST_REPORT.md`) | **LIVE TEST NOT RUN** |

---

## 4. Kriteria Lulus (Exit Criteria) Pra-Rilis `v0.1.0-mvp`

- [x] Audit statis lintas 6 modul selesai, seluruh temuan CRITICAL ditangani.
- [ ] Seluruh unit test, Robolectric test, lint, secret scan, `assembleDebug`, `assembleRelease`, dan `bundleRelease` lulus di CI *(diverifikasi setelah push Batch 6)*.
- [ ] Tidak ada critical security issue terbuka.
- [ ] Pengujian fisik Xiaomi C65 lulus (`DEVICE_TEST_CHECKLIST.md`) — **BLOCKED / menunggu pengguna**.
- [ ] Pengujian live OpenAI/Gemini minimal 1 model per provider aktif lulus (`PROVIDER_LIVE_TEST_REPORT.md`) — **LIVE TEST NOT RUN / menunggu API key pengguna**.
- [ ] Signing keystore release dikelola lokal oleh pengguna (tidak disimpan di Git).
