# MUSE NEXUS — Panduan Instalasi & Penggunaan (`v0.1.0-mvp`)

> Catatan: `README.md` di root repository dipertahankan utuh sebagai dokumen **Stage 1 Starter Kit**. Panduan ini menjelaskan cara menginstal, menguji, dan menggunakan build MVP MUSE NEXUS.

---

## 1. Spesifikasi Minimum

- Android 8.0+ (`minSdk = 26`, dioptimalkan hingga Android 15 / `targetSdk = 35`)
- RAM disarankan: 6 GB (diuji target Xiaomi C65)
- Koneksi internet untuk memanggil API OpenAI / Google Gemini
- API key milik sendiri (**BYOK — Bring Your Own Key**; tidak ada server perantara)

## 2. Mengunduh & Menginstal APK Pengujian

1. Buka GitHub Actions run terbaru pada branch `dev/batch-6-qa-release`.
2. Unduh artifact **`muse-nexus-debug-apk`**.
3. Ekstrak file `.zip`, lalu pindahkan file `.apk` ke HP Android Anda.
4. Instal APK (izinkan *"Install unknown apps"* sementara untuk file manager Anda bila diminta).
5. Untuk build **release** (`muse-nexus-release-unsigned-apk` / `muse-nexus-release-aab`), artifact bersifat **unsigned** dan harus ditandatangani dengan keystore lokal Anda sendiri sebelum dipasang atau didistribusikan.

## 3. Memulai Penggunaan

1. **Onboarding (`SCR-01`):** Pilih **Tambah Provider Pertama** atau **Jelajahi Offline (Lewati)**.
2. **Menambahkan Provider & API Key (`SCR-09` → `SCR-10`):**
   - Buka **Pengaturan → Provider & Keystore Vault**.
   - Pilih **OpenAI GPT** atau **Google Gemini**.
   - Masukkan API key Anda dan tekan **Simpan**. API key disimpan terenkripsi menggunakan **Android Keystore AES-256-GCM** dan tidak pernah ditampilkan kembali (hanya masked fingerprint `••••XXXX`).
   - Tekan **Ambil Daftar Model** lalu **Tes Koneksi**.
3. **Membuat Agent (`SCR-07` → `SCR-08`):** Tentukan provider, model, system prompt, serta parameter opsional yang didukung model.
4. **Chat (`SCR-02` → `SCR-03`):** Mulai percakapan, kirim pesan, pantau streaming, gunakan tombol **Hentikan** atau **Coba Lagi**, atau salin hasil sebagai Markdown.
5. **Broadcast (`SCR-04` → `SCR-05`):** Bandingkan jawaban dari beberapa agent sekaligus dengan batas konkurensi aman (default `2`).
6. **TaskChain (`SCR-04` → `SCR-06`):** Susun alur berurutan hingga 5 langkah dengan placeholder `{{initial_input}}` dan `{{prev_output}}`. Jika payload melebihi batas handoff, aplikasi meminta persetujuan eksplisit sebelum memotong konteks.
7. **Analitik & Pengaturan (`SCR-11` → `SCR-12`):** Pantau ringkasan 7/30 hari (token yang tidak dilaporkan provider selalu tampil `UNAVAILABLE`, tidak dikarang), atur tema/bahasa/konkurensi, atau lakukan **Export/Import JSON non-secret**.

## 4. Menjalankan Build & Test Lokal (Opsional di Komputer Dev)

```bash
./gradlew :provider-adapters:test :core-domain:test :core-security:test :core-data:test :core-runtime:test check test assembleDebug assembleRelease bundleRelease
```

Untuk menjalankan instrumented test (perlu perangkat/emulator terhubung):

```bash
./gradlew :core-security:connectedDebugAndroidTest :core-data:connectedDebugAndroidTest
```

## 5. Keamanan & Privasi

- Jangan pernah membagikan API key melalui chat, screenshot, atau repository Git.
- Export backup **tidak** menyertakan API key, `credentialRef`, token sesi, maupun riwayat percakapan.
- Cloud backup dan device transfer Android dinonaktifkan (`allowBackup="false"` + `data_extraction_rules.xml`).
