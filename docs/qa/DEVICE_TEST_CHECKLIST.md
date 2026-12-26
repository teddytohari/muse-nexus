# MUSE NEXUS — Physical Device QA Checklist (`v0.1.0-mvp`)

- **Target Perangkat:** Xiaomi C65
- **OS:** Android 15 (HyperOS)
- **RAM:** 6 GB
- **Build Artifact:** `muse-nexus-debug-apk` *(untuk uji debug)* atau `muse-nexus-release-unsigned-apk` *(setelah ditandatangani lokal)*
- **Status Keseluruhan Pengujian Fisik:** **NOT RUN** *(Remote Agent tidak memiliki akses perangkat fisik / ADB)*

> Isi kolom **Hasil** dengan `PASS`, `FAIL`, `BLOCKED`, atau `NOT RUN`, serta catatan singkat (tanpa API key atau prompt sensitif).

| No | Skenario Pengujian | Langkah Ringkas | Ekspektasi | Hasil | Catatan / Bukti |
|---|---|---|---|---|---|
| 1 | Install APK & First Launch | Install APK lalu buka dari launcher | Ikon adaptif MUSE NEXUS tampil normal, tidak crash saat cold start | NOT RUN | — |
| 2 | Onboarding & Navigasi 12 Layar | Dari SCR-01 tap Lewati; kunjungi SCR-02..SCR-12 | Seluruh 12 layar terbuka tanpa crash, tombol kembali bekerja konsisten | NOT RUN | — |
| 3 | Tambah Provider & Simpan API Key | SCR-09 → SCR-10, tambah OpenAI/Gemini + masukkan API key asli | Key tersimpan di Keystore, hanya masked fingerprint (`••••XXXX`) tampil; field input langsung kosong | NOT RUN | — |
| 4 | Restart App & Persistensi Kredensial | Tutup aplikasi dari Recents (swipe away), buka kembali | Konfigurasi provider & masked fingerprint tetap ada tanpa mengetik ulang key | NOT RUN | — |
| 5 | Chat Non-Streaming & Streaming | SCR-07 buat Agent → SCR-02/SCR-03 kirim pesan pendek | Teks tampil bertahap (streaming) atau utuh (non-streaming); token usage tampil jujur atau `N/A` | NOT RUN | — |
| 6 | Stop & Retry | Kirim prompt agak panjang, tekan Stop saat streaming; lalu uji Retry pada kondisi error | Streaming berhenti cepat; status `PARTIAL · Dihentikan`; retry tidak menggandakan prompt user | NOT RUN | — |
| 7 | Broadcast dengan 2 Agent | SCR-04 → SCR-05, pilih 2 agent, concurrency 2, jalankan | Kedua target berjalan paralel dengan progress terpisah; error 1 target tidak menghentikan target lain | NOT RUN | — |
| 8 | TaskChain dengan 2–3 Langkah | SCR-04 → SCR-06, susun 2–3 langkah memakai `{{prev_output}}`, jalankan | Langkah berurutan memakai output langkah sebelumnya; Handoff Inspector menampilkan payload; Pause/Resume bekerja | NOT RUN | — |
| 9 | Force-Stop Saat Proses Berjalan & Recovery | Mulai Chat/Broadcast/TaskChain → Force Stop dari Settings Android → buka lagi | Banner peringatan `INTERRUPTED` tampil; tidak ada auto-retry berbayar; item `QUEUED` juga menjadi `INTERRUPTED` | NOT RUN | — |
| 10 | Export / Import Settings (Non-Secret) | SCR-12 → Export JSON → periksa tidak ada API key/`credentialRef` → Import dengan pratinjau | Dialog konfirmasi menampilkan jumlah entitas; `SKIP_EXISTING` tidak menimpa data lama | NOT RUN | — |
| 11 | Ubah Tema & Bahasa | SCR-12 → ganti Dark/Light/System dan Indonesia/English | Tema & label utama `strings.xml` berubah seketika *(catatan: sebagian teks sekunder hardcoded masih ID)* | NOT RUN | — |
| 12 | Rotasi, Background/Foreground & Jaringan Putus-Sambung | Putar layar, pindah app 10 detik, aktifkan/nonaktifkan Airplane mode | Tidak crash, `OfflineBanner` muncul saat offline dan hilang saat online kembali, memory pressure pulih ke normal saat resume | NOT RUN | — |

---

## Pemeriksaan Tambahan Perangkat Fisik (Opsional tapi Direkomendasikan)

- [ ] Uji hapus Provider yang masih dipakai Agent → harus **ditolak** dan API key **tidak** terhapus dari Vault (`NOT RUN`).
- [ ] Uji tambah Provider baru dengan ID duplikat `openai` saat sudah ada → harus **ditolak** (`NOT RUN`).
- [ ] Uji `key` invalid (salah 1 karakter) → status `AUTH_INVALID` tanpa menampilkan isi key pada pesan error (`NOT RUN`).
- [ ] Uji `TaskChain` melebihi batas handoff → dialog persetujuan pemotongan konteks muncul (`NOT RUN`).
