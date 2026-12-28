# Angulus — Goniometer Digital Android

Aplikasi Android native (**Kotlin + Jetpack Compose**) untuk mengukur sudut secara presisi hingga **`0.01°`** pada foto dan *frame* video, dirancang untuk fisioterapi, ortopedi, analisis postur, podiatri, dan evaluasi *Range of Motion* (ROM) secara **100% offline**.

## Fitur Utama

- **4 Mode Pengukuran Sudut**
  - **Mode V (3 titik — 1 sudut)**: Mengukur ROM sendi tunggal (lutut, siku, bahu, pergelangan).
  - **Mode W (5 titik — 3 sudut berangkai)**: Analisis rantai multi-sendi & kurva tulang belakang.
  - **Mode X (4 titik — 2 garis berpotongan)**: Sudut Cobb, keselarasan fraktur, dan *hallux valgus* (otomatis menampilkan garis proyeksi putus-putus saat garis tidak berpotongan di dalam segmen).
  - **Mode N (4 titik — 2 sudut zigzag)**: Evaluasi postur dan sudut segmen berlawanan.
  - Mendukung tampilan **Sudut Dalam (`θ`)**, **Komplemen (`180° - θ`)**, **Refleks (`360° - θ`)**, serta **Lancip/Tumpul** (Mode X).
- **Kanvas Presisi Tinggi**
  - Perhitungan sudut isotropik dalam ruang piksel nyata (akurat di segala rasio foto).
  - **Magnifier Loupe `2.5x`** otomatis muncul berlawanan dengan posisi jari saat menggeser titik.
  - **Tombol Geser Halus (`1 px`)** arah kiri/atas/bawah/kanan untuk penyetelan presisi `0.01°`.
  - *Pinch-to-zoom* (`1x`–`8x`), pan 2 jari, Undo/Redo, serta *overlay* **Grid Bantu** & **Garis Plumb Postur**.
- **Media Input Lengkap**
  - **Kamera** langsung (dengan koreksi orientasi EXIF otomatis).
  - **Galeri Foto** & **Ekstraktor Frame Video** (dengan *filmstrip thumbnail*, *scrubber*, dan navigasi *frame-by-frame* `±33ms`, `±100ms`, `±1s`).
  - **Kanvas Latihan ROM Lutut** bawaan untuk uji coba langsung.
- **Anotasi, Riwayat Offline & Ekspor**
  - Anotasi teks yang dapat digeser langsung di atas foto + catatan klinis pasien & kategori sendi.
  - Penyimpanan riwayat lokal 100% offline (cari, filter kategori, duplikat, edit ulang, hapus).
  - Ekspor gambar PNG resolusi tinggi lengkap dengan footer laporan klinis ke **Galeri (`Pictures/Angulus`)** atau **Bagikan** ke WhatsApp/Email.

## Cara Build Ulang APK

```powershell
$env:JAVA_HOME = 'C:\Users\IRPAN\AppData\Local\Android\jdk-17\jdk-17.0.21.1+2'
$env:ANDROID_HOME = 'C:\Users\IRPAN\AppData\Local\Android\Sdk'
.\gradlew.bat testDebugUnitTest assembleDebug
```

File APK hasil build tersedia di:
`app/build/outputs/apk/debug/app-debug.apk`
