# MUSE NEXUS — Known Limitations (`v0.1.0-mvp`)

Dokumen ini mencatat seluruh keterbatasan nyata pada `v0.1.0-mvp` secara transparan.

---

## 1. Pengujian & Kualifikasi yang Belum Selesai

- **Pengujian perangkat fisik (Xiaomi C65, Android 15, RAM 6 GB):** **NOT RUN**.
- **Instrumented tests (`androidTest`) untuk Android Keystore & Room Android SQLite:** hanya dikompilasi di CI (`COMPILE ONLY`), belum dieksekusi di runtime perangkat/emulator.
- **Verifikasi Live API OpenAI & Gemini:** **LIVE TEST NOT RUN**. Status kualifikasi provider sengaja dipertahankan `UNQUALIFIED` hingga generasi live model nyata terverifikasi.
- **Release Signing:** Artifact release (`assembleRelease` / `bundleRelease`) bersifat **unsigned** karena keystore rilis tidak boleh disimpan di repository.

## 2. Keterbatasan Teknis & UX Saat Ini

1. **Provider MVP terbatas pada OpenAI GPT dan Google Gemini:** Anthropic Claude, OpenRouter, LiteLLM, Vikey, Ollama, dan Custom Provider masuk prioritas P1 (belum diimplementasikan).
2. **Cleartext HTTP lokal dinonaktifkan di MVP:** `network_security_config.xml` dan `ProviderEditorViewModel` menegakkan HTTPS-only untuk keamanan MVP. Dukungan lokal HTTP (mis. Ollama) memerlukan konfigurasi NSC per-domain di tahap P1.
3. **Sebagian label UI sekunder masih hardcoded Bahasa Indonesia:** Saat user memilih locale English, string utama dari `values-en/strings.xml` berubah, namun sejumlah judul dialog/label kecil/pesan error dari ViewModel masih berbahasa Indonesia.
4. **Hapus Agent / Provider dibatasi oleh FK `RESTRICT`:** Agent atau provider yang masih direferensikan oleh percakapan/Broadcast/TaskChain/riwayat eksekusi tidak dapat dihapus. *(Saat ini UI belum menyediakan tombol Archive untuk Agent meskipun DAO sudah mendukungnya.)*
5. **`FLAG_SECURE` belum diaktifkan pada layar input API key (`SCR-10`):** Screenshot/preview Recents belum diblokir saat pengguna mengetik API key.
6. **Zeroization memori JVM/ART bersifat best-effort:** Buffer `CharArray` pada `SecretVault` selalu dibersihkan di blok `finally`, tetapi salinan `String` imutabel pada boundary OkHttp header atau TextField Compose tidak dapat dijamin hilang seketika dari heap GC.
7. **Baseline Room Schema JSON (`1.json`) belum di-commit:** `exportSchema = true` sudah aktif dan di-upload lewat artifact CI `muse-nexus-room-schemas`, tetapi file perlu di-commit ke `core-data/schemas/` sebelum menaikkan database ke versi 2.
8. **Dialog picker model/preset/agent di Chat belum memiliki `verticalScroll`:** Jika akun OpenAI/Gemini mengembalikan puluhan model sekaligus, daftar di `AlertDialog` dapat terpotong di layar kecil.
9. **Streaming `ChatExecutionEngine` menulis ulang teks pesan bertahap (O(N²)) hingga 256 KB & `deltaBatch` terakhir dapat terbuang dari state in-memory saat cancel** (namun snapshot tersimpan di SQLite tetap konsisten).
10. **`LiteMarkdownText` adalah subset ringan** (heading, bullet, bold/italic/inline code, fenced code block) tanpa tabel/gambar/LaTeX; input sangat panjang dengan marker tak tertutup belum dibatasi panjangnya.
11. **`REPLACE_EXISTING` pada Import JSON** akan menghapus tautan `credentialRef` dan cache model pada provider yang ditimpa (sudah diperingatkan secara eksplisit pada dialog konfirmasi).
12. **Peringatan non-blocking GitHub Actions:** `actions/checkout@v4`, `actions/upload-artifact@v4`, dan `gradle/actions/setup-gradle@v4` menampilkan peringatan deprecation Node.js 20.
