# MUSE NEXUS — Performance & Stability Report (`v0.1.0-mvp`)

- **Target Perangkat:** Xiaomi C65, Android 15, RAM 6 GB
- **Status Pengukuran Runtime Fisik:** **NOT RUN** *(Remote Agent tidak memiliki akses perangkat fisik)*

> Sesuai prinsip kejujuran teknis, **target** dan **hasil aktual terukur** dipisahkan secara tegas. Tidak ada angka performa perangkat yang dikarang.

---

## 1. Ukuran Artifact (Diukur di CI GitHub Actions)

| Artifact | Target Awal | Hasil Aktual | Sumber Bukti |
|---|---|---|---|
| Debug APK (`muse-nexus-debug-apk`) | < 20 MB | Batch 5 baseline: `11.838.384 byte` (~11,3 MB) — *nilai Batch 6 dilaporkan dari CI terbaru* | GitHub Actions artifact `17899077726` |
| Release APK unsigned (`muse-nexus-release-unsigned-apk`, R8 minify + shrinkResources) | < 8 MB | *(diisi setelah CI Batch 6 selesai)* | GitHub Actions CI Batch 6 |
| Release AAB unsigned (`muse-nexus-release-aab`) | < 8 MB | *(diisi setelah CI Batch 6 selesai)* | GitHub Actions CI Batch 6 |

---

## 2. Metrik Runtime di Perangkat Fisik (Xiaomi C65)

| Metrik | Target Pra-Rilis | Hasil Aktual | Metode Pengukuran Pengguna | Status |
|---|---|---|---|---|
| Cold Start Time (time to initial display) | < 2.000 ms | **NOT RUN** | `adb shell am start -W` atau stopwatch manual setelah Force Stop | NOT RUN |
| RAM Saat Idle (PSS / Total) | < 180 MB | **NOT RUN** | `Developer Options → Running Services` / `adb shell dumpsys meminfo` | NOT RUN |
| RAM Saat Streaming Chat / Broadcast (2 agent) | < 260 MB | **NOT RUN** | Pantau saat 2 stream berjalan bersamaan | NOT RUN |
| CPU & Suhu / Baterai | Tidak panas berlebih / zero background drain | **NOT RUN** | Pantau selama 10 menit pemakaian aktif + 10 menit idle | NOT RUN |
| UI Responsiveness (scrolling chat/history panjang) | Lancar tanpa jank mencolok / ANR | **NOT RUN** | Uji scroll `LazyColumn` pada Chat & Analytics | NOT RUN |
| Stabilitas Broadcast (2–3 agent) | Zero crash, error terisolasi per target | **NOT RUN** (lulus unit test) | Jalankan Broadcast di perangkat nyata | NOT RUN |
| Perilaku Memory Pressure (`onTrimMemory`) | Background tidak memicu `RUNNING_CRITICAL` permanen | **FIXED di Batch 5 (`715fdf1`)**; uji fisik **NOT RUN** | Pindah app ke background lalu kembali ke foreground | NOT RUN |

---

## 3. Optimasi Arsitektur yang Sudah Diterapkan (Fakta Kode)

- Lazy manual DI (`AppContainer`) tanpa Hilt/Dagger reflection overhead.
- `material-icons-core` (bukan `material-icons-extended`) untuk menekan ukuran APK & DEX.
- Tidak ada `WebView` dan tidak ada permanent foreground service.
- `LazyColumn` dengan stable `key` di daftar Chat, Hub, Broadcast, TaskChain, Agents, Providers, dan Analytics.
- Default konkurensi `2` dengan penurunan otomatis di `ResourceBudgetManager` saat memory pressure.
- Streaming output memakai batch flush 50ms & batas persistensi (`BoundedTextAccumulator`).
