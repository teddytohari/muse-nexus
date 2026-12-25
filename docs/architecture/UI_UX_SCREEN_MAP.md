# MUSE NEXUS — UI/UX Screen Map

**Versi:** 1.0 (Stage 2 Draft)  
**Design System:** Jetpack Compose + Material 3 (Dynamic Color opsional + fallback palet gelap/terang kontras tinggi untuk layar HP).  
**Target Ergonomi:** Penggunaan satu tangan pada layar HP Android RAM 6 GB; dukungan font scaling sistem; tanpa animasi berat yang membebani GPU/RAM.

---

## 1. Struktur Navigasi Utama (4 Tab Bottom Bar)

```mermaid
flowchart TD
    START["App Launch (MainActivity)"] --> ONB{"First Run?"}
    ONB -- Ya --> SETUP["Onboarding Quick Setup (Skip atau Tambah Provider)"]
    ONB -- Tidak --> SHELL["Main Scaffold (4 Bottom Tabs)"]
    SETUP --> SHELL

    SHELL --> T1["Tab 1: Chat"]
    SHELL --> T2["Tab 2: Multi-Run"]
    SHELL --> T3["Tab 3: Agents & Presets"]
    SHELL --> T4["Tab 4: Settings & Providers"]

    T1 --> CHAT_DETAIL["Chat Detail Screen (Streaming)"]
    T1 --> CONV_LIST["Daftar Percakapan / Cari"]

    T2 --> BCAST["Broadcast Composer & Live Grid"]
    T2 --> CHAIN["Task Chain Builder & Step Runner"]
    T2 --> HANDOFF["Handoff / Truncation Review Sheet"]

    T3 --> AGENT_EDIT["Create / Edit Agent Profile"]
    T3 --> PRESET_EDIT["Create / Edit Prompt Preset"]

    T4 --> PROV_LIST["Provider & Capability Registry"]
    T4 --> PROV_EDIT["Add/Edit Provider & Vault Key"]
    T4 --> ANALYTICS["Local Usage & Event Log"]
    T4 --> EXPORT["Export/Import (Non-Secret) & About"]
```

> **Catatan P1/P2:** Di P1, tab **Settings & Providers** atau ikon badge teratas akan membuka **Decision Inbox** dan **Skill Manager** tanpa mengubah arsitektur navigasi inti.

---

## 2. Inventaris Layar MVP

| ID | Layar | Tujuan Utama | Komponen Kunci |
|---|---|---|---|
| SCR-01 | **Onboarding Quick Setup** | Memandu pengguna menambahkan provider pertama atau menjelajah offline (*skip*). | Status jujur: "App BYOK — tanpa server bawaan, API key tersimpan di Keystore HP". |
| SCR-02 | **Chat List & Search** | Daftar percakapan lokal, tombol *New Chat* (pilih Agent). | Badge provider/model, status run terakhir (`Complete`, `Canceled`, `Interrupted`, `Failed`), filter lokal. |
| SCR-03 | **Chat Detail (Streaming)** | Percakapan 1-on-1 streaming dengan Agent. | Top bar (Agent + model + capability chip), message bubbles (Markdown ringan), tombol **Stop** saat streaming, tombol **Retry** saat gagal, chip `Tokens: N/A` atau angka nyata, tombol export Markdown. |
| SCR-04 | **Multi-Run Hub** | Pusat orkestrasi Broadcast & Task Chain + riwayat run aktif/terhenti. | Segment switch (`Broadcast` / `Task Chain` / `History`), banner peringatan jika ada run `INTERRUPTED` akibat proses berhenti. |
| SCR-05 | **Broadcast Screen** | Kirim 1 prompt ke 2+ agent & bandingkan hasil secara berdampingan/kartu. | Multi-select Agent chips, slider konkurensi (`1`–`3`, default `2`), kartu hasil per-agent dengan status independen, tombol **Cancel All** / **Retry Failed Item**. |
| SCR-06 | **Task Chain Builder & Runner** | Susun & jalankan pipeline linear (maks 5 langkah di MVP). | List langkah berurutan, editor template `{{prev_output}}`, stepper status visual per-step, **Handoff Inspector** sheet, dialog persetujuan eksplisit saat truncation terjadi. |
| SCR-07 | **Agents & Presets** | Kelola profil Agent & template Prompt Preset. | Tab `Agents` & `Presets`, duplikasi cepat agent, tombol *Test in Chat*. |
| SCR-08 | **Agent Editor** | Form pembuatan/ubah profil Agent. | Nama, peran, dropdown Provider & Model (hanya dari provider terkonfigurasi), system prompt, parameter (`temperature`, `maxOutputTokens`) dinonaktifkan otomatis jika tidak didukung capability. |
| SCR-09 | **Provider Registry** | Daftar provider resmi/gateway/custom dengan status & capability badge. | Chip status (`Verified`, `Auth Invalid`, `Needs Key`, `Custom/Unverified`), badge kapabilitas (`Stream`, `Usage`, `Models`, dll.). |
| SCR-10 | **Add/Edit Provider & Vault Key** | Konfigurasi endpoint, autentikasi, API key, & tes koneksi. | Field API key masked (`••••a1b2`), tombol **Test Connection**, **Fetch Models**, **Delete Key** (dialog konfirmasi), peringatan privasi bahwa prompt dikirim ke host terpilih. |
| SCR-11 | **Local Analytics & Execution Log** | Statistik penggunaan lokal & log diagnostik teredaksi. | Ringkasan 7/30 hari (sukses/gagal/latensi/token tersedia), penanda eksplisit untuk respons tanpa data token (`UNAVAILABLE`), filter error, tombol hapus log lama. |
| SCR-12 | **Settings, Export/Import & About** | Preferensi global, manajemen backup non-secret, tema, bahasa, info build. | Bahasa (`ID`/`EN`/`System`), tema, default concurrency, Export/Import JSON non-secret (preview sebelum commit), *Clear Old Logs*, versi & hash build. |

---

## 3. Sketsa Wireframe Teks (Layar Kritis)

### Chat Detail (`SCR-03`)
```text
+------------------------------------------+
| <-  Arsitek Kode  [OpenAI · Stream]  [:] |
+------------------------------------------+
|  [User]                                  |
|  Bandingkan Room vs SQLDelight untuk     |
|  HP RAM 6 GB.                            |
|                                          |
|  [Arsitek Kode]             ● Streaming  |
|  Room lebih ringkas di ekosistem Compose |
|  karena dukungan Paging & KSP...         |
|  Tokens: N/A (menunggu selesai)          |
+------------------------------------------+
| [ Preset ] [ Tulis pesan...    ] [ Stop ]|
+------------------------------------------+
```

### Broadcast Live View (`SCR-05`)
```text
+------------------------------------------+
| <-  Broadcast  (Konkurensi: 2)   [Batal] |
+------------------------------------------+
| Prompt: "Ringkas risiko offline-first"   |
+------------------------------------------+
| [Agent A · OpenAI]     ✓ Succeeded 1.8s  |
| Ringkasan: ...             Tokens: 214   |
|                        [Salin] [Buka]    |
+------------------------------------------+
| [Agent B · Gemini]     ● Streaming...    |
| 1. Konflik data lokal...         [Stop]  |
+------------------------------------------+
| [Agent C · Claude]     ! Failed (401)    |
| API key ditolak. Cek Vault. [Retry Item] |
+------------------------------------------+
```

### Task Chain Truncation Warning (`SCR-06` Sheet)
```text
+------------------------------------------+
| ⚠ Peringatan Pemotongan Konteks          |
+------------------------------------------+
| Output Langkah 1 (24.300 karakter)       |
| melebihi batas handoff (16.000).         |
|                                          |
| [Lihat Output Penuh]  [Edit Batas Run]   |
| [ Lanjutkan (Potong) ]   [ Batal Chain ] |
+------------------------------------------+
```

---

## 4. State UI Wajib di Setiap Layar

Setiap layar yang menampilkan data/jaringan wajib menangani 6 state secara eksplisit (tidak boleh layar putih kosong atau spinner abadi):
1. **Empty:** Ajakan aksi jelas (mis. *"Belum ada provider. Tambah API key pertama Anda."*).
2. **Loading:** Indikator ringan (tidak memblokir navigasi kembali).
3. **Streaming / Partial:** Indikator progres + tombol **Stop** + label jujur `Partial / Incomplete` jika dihentikan.
4. **Error:** Kategori error manusiawi + `recoveryHint` (mis. tombol ke *Provider Vault* pada `401`, tombol *Retry* pada timeout/5xx).
5. **Offline:** Tetap bisa membaca data lokal; banner non-intrusif *"Tidak ada koneksi internet"*.
6. **Unsupported Capability:** Kontrol disembunyikan atau dinonaktifkan dengan penjelasan singkat (mis. *"Provider ini tidak mendukung temperature"*).

---

## 5. Kaidah Performa UI & Aksesibilitas (RAM 6 GB)

- Gunakan `LazyColumn` dengan `key` stabil dan `remember`/derivedState agar daftar pesan tidak *recompose* seluruh item saat 1 token masuk.
- Batasi parsing Markdown di chat ke subset ringan yang teruji (heading, bold/italic, list, code block monospace + tombol copy) agar tidak boros CPU/memori.
- Minimum touch target `48dp × 48dp`, kontras teks minimal `4.5:1` (WCAG AA), dan `contentDescription` pada seluruh tombol ikon.
- Jangan memakai warna sebagai satu-satunya indikator status (selalu gabungkan **ikon + label teks + warna**).
