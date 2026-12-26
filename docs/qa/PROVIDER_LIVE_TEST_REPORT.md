# MUSE NEXUS — Provider Live Verification Report (`v0.1.0-mvp`)

- **Status Keseluruhan:** **LIVE TEST NOT RUN**
- **Alasan:** Tidak ada API key OpenAI atau Google Gemini pengguna yang tersedia di lingkungan CI / Remote Agent. Sesuai kebijakan keamanan, API key **tidak boleh** dikirim melalui chat, di-commit ke Git, atau dicatat di log CI.

---

## 1. Prosedur Aman Verifikasi Live (Untuk Pengguna)

1. Pasang APK MUSE NEXUS pada Xiaomi C65.
2. Buka **Pengaturan → Provider & Keystore Vault → Tambah Provider** (`SCR-10`).
3. Masukkan API key **langsung di UI aplikasi** (disimpan terenkripsi di Android Keystore AES-256-GCM).
4. Jalankan langkah berikut secara berurutan untuk **OpenAI GPT** dan **Google Gemini**:
   - **Test Connection** (`GET /models?limit=1` / `GET /models?pageSize=1`): memverifikasi konektivitas & autentikasi. *(Catatan jujur: aplikasi sengaja **tidak** mengubah status kualifikasi menjadi `VERIFIED_LIVE` hanya dari `GET /models`.)*
   - **Ambil Daftar Model**: pastikan daftar model resmi akun Anda muncul.
   - **1 Respons Non-Streaming**: gunakan model yang tersedia pada akun Anda dengan prompt singkat (mis. *"Balas dengan satu kata: OK"*).
   - **1 Respons Streaming**: kirim prompt 2–3 kalimat, verifikasi token mengalir bertahap.
   - **Stop**: hentikan generasi di tengah streaming, pastikan status `PARTIAL · Dihentikan`.
   - **Error Handling**: uji model tidak valid atau key sementara salah → verifikasi kategori error (`MODEL_NOT_FOUND` / `AUTH_INVALID`) tanpa membocorkan credential.
   - **Token Usage**: periksa apakah provider mengembalikan token usage (`REPORTED_BY_PROVIDER`) atau memang tidak tersedia (`UNAVAILABLE`).

---

## 2. Tabel Pencatatan Hasil Live Test (Jangan Catat API Key / Prompt Sensitif)

| Provider | Model ID | Tanggal | Test Connection | List Models | Non-Streaming | Streaming | Stop | Error Handling | Token Usage Aktual | Status Kualifikasi | Kategori Error (Jika Gagal) |
|---|---|---|---|---|---|---|---|---|---|---|---|
| OpenAI GPT (`openai`) | *(isi sesuai akun)* | — | NOT RUN | NOT RUN | NOT RUN | NOT RUN | NOT RUN | NOT RUN | NOT RUN | `UNQUALIFIED` / `LIVE TEST NOT RUN` | — |
| Google Gemini (`gemini`) | *(isi sesuai akun)* | — | NOT RUN | NOT RUN | NOT RUN | NOT RUN | NOT RUN | NOT RUN | NOT RUN | `UNQUALIFIED` / `LIVE TEST NOT RUN` | — |

---

## 3. Catatan Kontrak Mock vs Live

- **MOCK / CONTRACT (`MockWebServer`):** Sudah lulus pada modul `:provider-adapters` (`OpenAiProviderAdapterTest`, `GeminiProviderAdapterTest`, `SafeRedirectAndHttpEngineTest`, `SseParserTest`).
- **LIVE (`VERIFIED_LIVE`):** **Belum ada** provider atau model yang diklaim `VERIFIED_LIVE` sampai kolom Non-Streaming dan Streaming pada tabel di atas lulus langsung di perangkat pengguna.
