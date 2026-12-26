# MUSE NEXUS — Release Readiness (`v0.1.0-mvp`)

- **Branch:** `dev/batch-6-qa-release`
- **Versi:** `0.1.0-mvp` (`versionCode = 3`)
- **Application ID:** `id.musenexus.app` (debug: `id.musenexus.app.debug`)
- **SDK:** `minSdk = 26`, `targetSdk = 35`, `compileSdk = 35`
- **Rilis Publik / Play Store:** **TIDAK DILAKUKAN** (menunggu persetujuan pengguna & penyelesaian checklist BLOCKED)

---

## 1. Checklist Konfigurasi Rilis

| Item | Status | Keterangan Aktual |
|---|---|---|
| Application ID & Versioning | DONE | `id.musenexus.app`, `versionCode = 3`, `versionName = "0.1.0-mvp"` |
| Launcher Icon | DONE | Adaptive vector icon (`mipmap-anydpi-v26/ic_launcher.xml` + `ic_launcher_round.xml` + monochrome Android 13+) |
| App Name & Localization | PARTIAL | Nama `MUSE NEXUS`, resource ID (`values/`) dan EN (`values-en/`) lengkap (159 key); sebagian label sekunder hardcoded masih ID (lihat `KNOWN_LIMITATIONS.md`) |
| AndroidManifest Permissions | DONE | Minimal: `INTERNET` dan `ACCESS_NETWORK_STATE` saja |
| Network Security Configuration | DONE | `cleartextTrafficPermitted="false"` (HTTPS-only untuk OpenAI & Gemini MVP) |
| Backup & Data Extraction Policy | DONE | `allowBackup="false"` + `data_extraction_rules.xml` (API 31+) + `backup_rules.xml` (API 26–30) mengecualikan seluruh domain |
| R8 / Minification & `shrinkResources` | DONE (build verified in CI) | Keep rules terarah di `app-android/proguard-rules.pro` untuk `kotlinx.serialization`, domain enums, Room entities, dan optional OkHttp TLS providers |
| Release APK & AAB | DONE (unsigned) | Dibangun di CI (`assembleRelease` + `bundleRelease`) **tanpa** keystore signing di Git |
| Release Signing Keystore | **BLOCKED (oleh pengguna)** | Tidak boleh disimpan di Git; buat keystore lokal pribadi jika hendak merilis APK/AAB bertanda tangan |
| Secret Scan | DONE | Regex CI diperluas mencakup `sk-`, `AIza`, `ghp_`, `AKIA`, dan blok private key PEM |
| Physical Device QA (Xiaomi C65) | **BLOCKED / NOT RUN** | Lihat `docs/qa/DEVICE_TEST_CHECKLIST.md` |
| Live Provider Verification | **BLOCKED / LIVE TEST NOT RUN** | Lihat `docs/qa/PROVIDER_LIVE_TEST_REPORT.md` |
| Instrumented `androidTest` Runtime | **COMPILE ONLY** | `AndroidKeystoreSecretVaultInstrumentedTest` & `NexusDatabaseInstrumentedTest` dikompilasi di CI; runtime menunggu perangkat/emulator |

---

## 2. Inventaris Dependency & Lisensi Utama

*(Berdasarkan `gradle/libs.versions.toml` — seluruhnya library open-source standar tanpa dependency proprietary.)*

| Dependency | Versi | Lisensi Umum |
|---|---|---|
| Kotlin & `kotlinx-coroutines` & `kotlinx-serialization-json` | `2.0.21` / `1.9.0` / `1.7.3` | Apache-2.0 |
| AndroidX Core KTX, Activity Compose, Lifecycle, Navigation, Room, DataStore | `1.15.0` / `1.9.3` / `2.8.7` / `2.8.5` / `2.6.1` / `1.1.1` | Apache-2.0 |
| Jetpack Compose BOM (`ui`, `graphics`, `material3`, `material-icons-core`) | `2024.12.01` | Apache-2.0 |
| OkHttp (`okhttp`, `mockwebserver` test-only) | `4.12.0` | Apache-2.0 |
| JUnit 4 (test-only) | `4.13.2` | EPL-1.0 |
| Robolectric (test-only) | `4.13` | MIT |
| AndroidX Test (`core`, `runner`, `ext-junit`, test-only) | `1.6.1` / `1.6.2` / `1.2.1` | Apache-2.0 |

*(Disarankan menjalankan plugin verifikasi lisensi penuh saat hendak mendistribusikan secara publik.)*

---

## 3. Panduan Singkat Instalasi & Pengujian

Lihat [RELEASE_README.md](file:///home/antigravity/teddytohari/muse-nexus/docs/release/RELEASE_README.md) *(catatan: `README.md` root dipertahankan utuh sebagai dokumen Stage 1 Starter Kit)*.

---

## 4. Keputusan Kesiapan Rilis

- **Internal Debug QA di Xiaomi C65:** **READY** (install `muse-nexus-debug-apk`).
- **Production / Public Release (`v0.1.0-mvp`):** **NOT READY YET (BLOCKED)** sampai:
  1. Checklist fisik Xiaomi C65 (`DEVICE_TEST_CHECKLIST.md`) selesai `PASS`.
  2. Minimal pengujian live OpenAI atau Gemini selesai (`PROVIDER_LIVE_TEST_REPORT.md`).
  3. Signing keystore lokal disiapkan & smoke-test pada APK release bertanda tangan lulus (terutama R8 serialization & Keystore vault).
  4. Baseline Room schema JSON `1.json` di-commit ke `core-data/schemas/`.
