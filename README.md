# ZenRead Native

Pembaca manga & manhwa Android yang dibangun **dari nol** dengan Kotlin +
Jetpack Compose (Material 3). Ini proyek terpisah dari fork Mihon
(`Kaisen-7/ZenRead`); paket aplikasinya `id.zen.zenread.native` supaya bisa
terpasang berdampingan dengan APK fork (`id.zen.zenread`) maupun Mihon asli.

- minSdk 26, targetSdk/compileSdk 35
- Single activity, navigasi state sendiri (tanpa library navigation)
- Dependensi minimal: AndroidX Core, Activity Compose, Compose BOM +
  Material 3, kotlinx-coroutines. Tanpa Coil, Room, atau Hilt.
- Persistensi: SharedPreferences (favorit, chapter terbaca, terakhir dibaca,
  riwayat, daftar sumber lokal, mode reader, posisi halaman per chapter).

## Fitur v0.3.0 — reader horizontal + zoom

- **Tiga mode reader**, bisa diganti dari panel pengaturan di dalam reader
  (ikon roda gigi) atau dari tab **Lainnya** sebagai mode bawaan:
  - **Vertikal**: scroll ke bawah (perilaku v0.2).
  - **Kiri → kanan**: geser halaman seperti buku biasa.
  - **Kanan → kiri**: gaya manga, halaman berikutnya dengan geser ke kanan.
  Mode tersimpan **per judul** (mengalahkan mode bawaan global); mengganti
  mode di reader juga memperbarui mode bawaan untuk judul berikutnya.
- **Zoom** di mode horizontal: cubit dua jari untuk zoom 1x–4x, geser satu
  jari untuk pan saat ter-zoom (swipe halaman nonaktif selama ter-zoom),
  ketuk dua kali untuk zoom 2x di titik ketuk / kembali 1x. Zoom reset
  saat ganti halaman dan offset pan dibatasi supaya halaman tidak hilang
  dari layar.
- **Zona ketuk**: sisi kiri/kanan layar untuk halaman sebelum/sesudah
  mengikuti arah mode (di kanan-ke-kiri, sisi kiri = berikutnya), ketuk
  tengah untuk tampil/sembunyi UI reader.
- **Slider lompat halaman** + indikator "Halaman X dari Y" di UI reader;
  arah slider mengikuti mode (kanan-ke-kiri: awal di kanan). Swipe melewati
  halaman terakhir menampilkan kartu akhir chapter dengan tombol lanjut.
- **Posisi halaman terakhir per chapter tersimpan**: membuka chapter yang
  sama melanjutkan dari halaman terakhir di semua mode.

## Fitur v0.2.0 — baca file lokal CBZ/folder

- **Tambah folder lokal** lewat Storage Access Framework
  (`OpenDocumentTree`) dan **tambah file CBZ/ZIP** (`OpenMultipleDocuments`).
  Izin akses bersifat persisten per folder/file yang dipilih, jadi tetap
  terbaca setelah aplikasi ditutup atau HP restart. ZenRead **tidak**
  meminta izin penyimpanan luas (`MANAGE_EXTERNAL_STORAGE`).
- **Kelola sumber** di tab Jelajah: daftar folder/file yang ditambah,
  tombol pindai ulang per sumber, dan hapus sumber dari ZenRead (file asli
  tidak disentuh). Izin yang dicabut atau file yang hilang menampilkan
  pesan jelas, bukan crash.
- Judul lokal tampil menyatu di **Perpustakaan** dan **Jelajah**, bisa
  dicari, difavoritkan, masuk **Riwayat**, dengan status chapter
  terbaca/terakhir dibaca yang persisten (ID stabil berbasis URI).
  Katalog contoh fiktif tetap ada dengan penanda **Contoh**; judul dari
  file Master berpenanda **Lokal**.
- **Sampul** judul lokal = gambar pertama chapter pertama (thumbnail
  ter-sample). **Reader** menampilkan gambar asli dari folder maupun dari
  dalam CBZ, decode ter-sample mendekati lebar layar (~1080px) di
  background thread supaya gambar besar tidak membuat aplikasi kehabisan
  memori, lengkap dengan indikator memuat dan pesan error per halaman.

### Konvensi struktur folder

Folder yang dipilih adalah sumber perpustakaan. Setiap subfolder langsung
di dalamnya adalah satu judul komik. Di dalam folder judul:

- subfolder = satu chapter (gambar di dalamnya, termasuk subfolder lagi,
  menjadi halaman),
- file `.cbz`/`.zip` = satu chapter,
- gambar langsung (`.jpg .jpeg .png .webp .gif`) digabung menjadi satu
  chapter "Gambar".

File CBZ tunggal yang ditambah langsung menjadi satu judul dengan satu
chapter. Urutan chapter dan halaman memakai natural sort (Chapter 2
sebelum Chapter 10; halaman 2 sebelum 10). File non-gambar, file
tersembunyi, dan folder `__MACOSX` diabaikan. Bila folder yang dipilih
tidak punya subfolder, folder itu sendiri diperlakukan sebagai satu judul.

Contoh:

```
Komik/
  Pedang Fajar/
    Chapter 1/  001.jpg, 002.jpg, ...
    Chapter 2.cbz
    Chapter 10/ 001.jpg, ...
  Kota Awan/
    001.jpg, 002.jpg, ...
```

## Fitur v0.1.0 (fondasi)

- **Perpustakaan**: grid sampul, chip kategori, pencarian, favorit.
- **Jelajah**: sumber dan katalog yang bisa dicari.
- **Detail**: sampul, sinopsis, tombol favorit, tombol mulai/lanjut baca,
  daftar chapter dengan status sudah dibaca.
- **Reader**: mode vertikal scroll, ketuk halaman untuk tampil/sembunyi UI,
  indikator progres halaman, tombol chapter sebelum/sesudah.
- **Riwayat** dan **Lainnya** (info aplikasi + statistik).

Judul contoh bawaan adalah fiktif orisinal yang digambar dengan Compose —
tidak ada gambar atau konten berhak cipta di dalam aplikasi ini. Konten
asli berasal dari file lokal pilihan pengguna sendiri.

## Cara build

Butuh JDK 17 dan Android SDK (platform 35, build-tools 35.0.0).

```bash
export JAVA_HOME=/path/ke/jdk17
export ANDROID_HOME=/path/ke/android-sdk
echo "sdk.dir=$ANDROID_HOME" > local.properties
gradle :app:assembleDebug
gradle :app:testDebugUnitTest   # unit test logika pindai + reader
```

APK debug hasil build ada di `app/build/outputs/apk/debug/app-debug.apk`.

Versi toolchain: Gradle 8.9, Android Gradle Plugin 8.7.3, Kotlin 2.0.21,
Compose BOM 2024.12.01, JDK 17 (Temurin).

## Roadmap (rencana, belum tersedia)

- Sistem sumber/ekstensi online supaya katalog bisa diisi dari sumber
  pilihan pengguna
- Unduh chapter untuk dibaca offline
- Backup & restore perpustakaan
- Kategori kustom dan penyaringan perpustakaan yang lebih lengkap
