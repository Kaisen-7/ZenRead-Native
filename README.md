# ZenRead Native

Pembaca manga & manhwa Android yang dibangun **dari nol** dengan Kotlin +
Jetpack Compose (Material 3). Ini proyek terpisah dari fork Mihon
(`Kaisen-7/ZenRead`); paket aplikasinya `id.zen.zenread.native` supaya bisa
terpasang berdampingan dengan APK fork (`id.zen.zenread`) maupun Mihon asli.

- minSdk 26, targetSdk/compileSdk 35, versi **1.1.2** (versionCode 13)
- Single activity, navigasi state sendiri (tanpa library navigation)
- Dependensi: AndroidX Core, Activity Compose, Compose BOM + Material 3,
  kotlinx-coroutines. Sejak v1.1 ditambah pustaka yang diharapkan ekstensi
  Mihon/Tachiyomi dari aplikasi induk: OkHttp, Jsoup, RxJava 1, Injekt,
  kotlinx-serialization-json, AndroidX Preference (lihat `NOTICE.md`).
- Persistensi: SharedPreferences (favorit, terbaca, riwayat, posisi halaman,
  mode reader, kategori, metadata judul online/impor, tautan AniList,
  pengaturan). Unduhan chapter disimpan di penyimpanan internal aplikasi.
- Izin: `INTERNET` (sumber online, AniList, repo ekstensi),
  `POST_NOTIFICATIONS` (diminta hanya saat fitur notifikasi diaktifkan),
  `QUERY_ALL_PACKAGES` (melihat ekstensi Tachiyomi/Mihon yang terpasang),
  dan `REQUEST_INSTALL_PACKAGES` (memasang APK ekstensi lewat installer
  sistem, selalu dengan konfirmasi pengguna). File lokal dibaca lewat
  Storage Access Framework per folder/file pilihan pengguna, tanpa izin
  penyimpanan luas.
- Lisensi: MIT (lihat `LICENSE`); lapisan kompatibilitas ekstensi
  diadaptasi dari Mihon berlisensi Apache 2.0 (lihat `NOTICE.md`).

## Fitur v1.1.2 — Cloudflare + bersih-bersih

- **CloudflareInterceptor** kini terpasang di klien HTTP bawaan yang
  dipakai ekstensi (ekstensi Keiyoushi memeriksanya; tanpa ini sumber
  seperti Shinigami gagal dibuka). Bila situs menjawab tantangan
  Cloudflare, ZenRead menyelesaikannya lewat WebView tersembunyi,
  menyimpan cookie `cf_clearance`, lalu mengulangi permintaan sekali.
  Tantangan interaktif yang butuh klik manusia tetap tidak bisa
  diselesaikan otomatis; pesan kesalahannya kini ramah Bahasa
  Indonesia dengan rincian teknis kecil di bawahnya.
- **Komik contoh fiktif dihapus** sepenuhnya. Perpustakaan dan Jelajah
  hanya berisi judul lokal, online, ekstensi, dan impor. Data lama
  yang menunjuk judul contoh (favorit, riwayat, posisi, kategori)
  dibersihkan otomatis, termasuk dari backup lama.
- Panel sumber terpilih dirapikan: layar tersendiri yang ringkas,
  tombol Cari/Populer/Terbaru satu baris tanpa patah kata, pencarian
  lokal hanya di katalog lokal.

## Fitur v1.1.1 — Jelajah seperti Mihon

- Jelajah punya tab atas **Sumber | Ekstensi** (badge angka di tab
  Ekstensi = jumlah pembaruan tertunda).
- Tab **Ekstensi** adalah satu daftar bergulir berkelompok seperti
  Mihon: **Pembaruan tertunda** (dengan tombol **Perbarui semuanya**,
  dipasang satu per satu lewat installer sistem), **Terpasang**, lalu
  ekstensi yang tersedia per bahasa (Indonesia paling atas, lalu semua
  bahasa (all), Inggris, dan bahasa lain) — ekstensi terpasang tidak
  diduplikasi di daftar tersedia. Baris: ikon, nama, repo,
  "Indonesia • versi", badge **18+**, ikon roda gigi (pengaturan:
  aktif/nonaktif, jelajahi, info) dan ikon unduh di kanan. Pencarian
  tersedia; bawaan semua tampil termasuk 18+ ber-badge, dengan pilihan
  **Sembunyikan 18+** yang terlihat jelas.
- Kelola repo dari menu titik tiga > **Tempat ekstensi** (daftar repo,
  tambah URL `index.pb`, hapus, segarkan, pasang dari file APK).
  Repo bawaan Keiyoushi dimuat otomatis saat tab Ekstensi pertama
  dibuka; menambah repo langsung memuat dan menampilkan daftarnya.
- Tab **Sumber** berkelompok seperti Mihon: **Disematkan** (pin),
  **Terakhir digunakan**, **Semua**, **Indonesia**, bahasa lain, dan
  **Lainnya** (MangaDex). Tiap baris: ikon, nama, bahasa, tautan
  **Terbaru** (atau Populer bila sumber tidak mendukung terbaru), dan
  ikon pin untuk menyematkan sumber ke atas. Pin dan terakhir
  digunakan tersimpan persisten dan ikut backup. Ketuk baris membuka
  panel sumber tersendiri yang ringkas (nama sumber + tombol kembali
  ke daftar sumber, Cari/Populer/Terbaru satu baris, filter, lalu
  daftar hasil); daftar sumber tidak ikut tampil selama panel terbuka.
  Di bawah daftar sumber ada bagian **Sumber lokal** dan **Katalog
  lokal & tersimpan** (judul lokal + online/impor tersimpan) dengan
  pencarian lokalnya sendiri.

## Fitur v1.1.0 — ekstensi Mihon/Tachiyomi + repo Keiyoushi

### Ekstensi terpasang

- ZenRead mendeteksi APK ekstensi Tachiyomi/Mihon yang sudah terpasang di
  perangkat (uses-feature `tachiyomi.extension`), memuat kelas sumbernya,
   dan menampilkannya di kelompok **Terpasang** tab Ekstensi Jelajah:
  nama, versi, versi lib, tanda NSFW, saklar aktif/nonaktif per sumber,
  dan tombol jelajahi. Ekstensi yang sama dengan yang dipakai Mihon bisa
  langsung dipakai tanpa pasang ulang.
- Sumber ekstensi masuk daftar sumber di Jelajah berdampingan dengan
  MangaDex: **Cari** (dengan filter dasar teks/checkbox/select/tri-state
  bila ekstensi menyediakannya), **Populer**, dan **Terbaru** bila
  didukung. Judulnya bisa difavoritkan, dibaca dengan reader yang sama,
  diunduh offline, dan masuk riwayat/kategori/backup seperti judul
  online lain.
- Versi lib yang didukung: **1.4–1.7**. Ekstensi rusak atau versi lib
  di luar rentang ditampilkan dengan pesan kesalahan per ekstensi,
  tidak menjatuhkan aplikasi.
- API ekstensi (`eu.kanade.tachiyomi.source.*`, network, util)
  diadaptasi dari Mihon (Apache 2.0, lihat `NOTICE.md`), termasuk
  NetworkHelper + cookie jar bersama, GET/POST, `asJsoup`, `parseAs`,
  rate-limit interceptor, dan Injekt. Preferensi ekstensi
  (ConfigurableSource) tersimpan per sumber; layar pengaturannya belum
  ditampilkan, jadi ekstensi berjalan dengan nilai bawaannya.

### Repo ekstensi (Keiyoushi)

- Sub-tab **Tersedia** mengambil index repo (`index.pb`, gzip protobuf
  yang di-parse sendiri) dan menampilkan ekstensi yang bisa dipasang
  berkelompok per bahasa: cari, badge 18+, ikon, versi, status
  terpasang/pembaruan tersedia. Index di-cache lokal dengan waktu ambil
  supaya daftar tetap tampil offline; tombol segarkan mengambil ulang.
- Repo bawaan: **Keiyoushi**
  (`https://github.com/keiyoushi/extensions/raw/repo/index.pb`), dipilih
  oleh pemilik aplikasi. Menu **Kelola repo** untuk menambah/menghapus repo lain
  (URL `index.pb` https) dan memasang ekstensi dari file APK pilihan
  sendiri. Repo tersimpan persisten dan ikut backup.
- Memasang ekstensi mengunduh APK ke cache, **memverifikasi tanda
  tangannya cocok dengan fingerprint repo**, lalu membuka installer
  sistem — pengguna selalu mengonfirmasi, tidak pernah diam-diam.
  Android mungkin meminta izin "Pasang aplikasi tidak dikenal" untuk
  ZenRead terlebih dahulu. Setelah terpasang, daftar Terpasang
  disegarkan otomatis saat kembali ke aplikasi.
- Fingerprint kunci penandatangan repo ditampilkan di Kelola repo, diingat
  pertama kali dipercaya, dan **diperingatkan bila berubah**.

### Peringatan keamanan

Ekstensi adalah **kode pihak ketiga yang berjalan di dalam ZenRead**
dengan izin yang sama seperti aplikasi ini. Pasang hanya ekstensi dari
repo yang benar-benar dipercaya. ZenRead tidak mengunduh atau memasang
ekstensi apa pun secara bawaan/diam-diam.

### Batasan jujur v1.1

- Tantangan Cloudflare diselesaikan lewat WebView tersembunyi sejak
  v1.1.2, tetapi tantangan interaktif (klik manusia/Turnstile) tetap
  tidak bisa dilewati otomatis.
- Layar pengaturan ekstensi belum ditampilkan (nilai bawaan dipakai).
- Ekstensi yang membutuhkan pustaka induk di luar yang disediakan
  (mis. API internal Mihon yang lebih baru) bisa gagal dimuat; pesan
  kesalahannya ditampilkan per ekstensi.
- Pencarian hanya halaman pertama hasil; belum ada gulir tanpa akhir.

## Fitur v1.0.0

### Sumber online (MangaDex)

- Tab **Jelajah** menampilkan daftar sumber online dengan saklar
  aktif/nonaktif. Sumber bawaan pertama: **MangaDex** lewat API publik
  resminya (`api.mangadex.org`), User-Agent `ZenRead/1.0`.
- **Cari judul** dan daftar **Populer**; detail menampilkan sampul
  (`uploads.mangadex.org`), sinopsis, status, dan daftar chapter bahasa
  **Indonesia + Inggris** (bahasa ditandai `[ID]`/`[EN]` per chapter).
  Chapter eksternal (tautan keluar) disaring. Content rating dibatasi
  **safe + suggestive** saja.
- Halaman chapter diambil lewat endpoint at-home MangaDex dan dibaca
  dengan reader yang sama (3 mode + zoom + posisi + riwayat). Sampul dan
  halaman jaringan memakai cache memori + disk sederhana dan decode
  tersampling.
- Judul online yang difavoritkan masuk Perpustakaan dengan metadata
  tersimpan, jadi tetap tampil saat offline.
- Error jaringan/rate-limit ditampilkan sebagai pesan ramah dengan tombol
  **Coba lagi**; semua layar online punya indikator loading.
- Sejak v1.1 MangaDex berdampingan dengan sumber dari ekstensi
  Tachiyomi/Mihon (lihat bagian Ekstensi di bawah).

### Unduh chapter offline

- Tombol **Unduh** per chapter online di halaman detail, plus tombol
  **Unduh 5 chapter belum terbaca**.
- Progres unduhan tampil per chapter; halaman disimpan ke penyimpanan
  internal aplikasi. Reader otomatis memakai salinan unduhan bila ada
  (badge **Terunduh** di daftar chapter).
- Kelola unduhan di tab **Lainnya**: daftar chapter terunduh, ukuran,
  hapus per chapter.
- Unduhan ditulis ke folder sementara dan dipindah sekaligus setelah
  lengkap; unduhan yang gagal di tengah jalan tidak meninggalkan chapter
  setengah jadi yang dianggap lengkap.

### Kategori perpustakaan

- Buat/ubah nama/hapus kategori di tab **Lainnya** (mis. Manhwa, Manga,
  Selesai). Hapus kategori tidak menghapus judul di dalamnya.
- Tetapkan judul (lokal/online/impor) ke banyak kategori dari
  halaman detail (**Atur kategori**).
- Chip filter kategori tampil di Perpustakaan di samping chip bawaan
  (Semua/Favorit/Lokal/Online/Impor Mihon) dan kategori pengguna.

### Backup & restore

- **Ekspor** di tab Lainnya menulis satu file JSON pilihan pengguna
  (nama usulan `zenread-backup-YYYYMMDD.json`): favorit, riwayat, status
  terbaca, posisi halaman, mode reader global + per judul, kategori +
  penugasan, metadata judul online/impor, tautan AniList, sumber lokal,
  dan pengaturan. Ada penanda `format` + `version`.
- **Impor** memvalidasi file (pesan jelas bila rusak/bukan backup
  ZenRead/dari versi lebih baru), lalu menawarkan **Gabung** (melengkapi
  data sekarang) atau **Timpa** (mengganti data sekarang).
- Token AniList **tidak pernah** ikut backup. Sumber lokal ikut tercatat
  sebagai URI, tetapi izin foldernya mungkin perlu diberikan ulang di
  perangkat baru.

### Impor backup Mihon

- Pilih file `.tachibk` (gzip protobuf) di tab Lainnya. Parser wire-format
  protobuf ditulis sendiri tanpa library; yang diekstrak: judul, penulis,
  genre, sampul, kategori, dan jumlah chapter terbaca.
- Pratinjau jumlah judul/kategori/chapter terbaca ditampilkan sebelum
  impor. Hasilnya entri metadata berlabel **Impor Mihon** di Perpustakaan.
- **Catatan jujur:** entri impor belum bisa dibaca sampai dicocokkan ke
  sumber online/lokal — halaman detailnya menyediakan tombol **Cari judul
  ini di MangaDex**. File rusak ditolak dengan pesan jelas.

### AniList

- Dari halaman detail, **Cari & tautkan AniList** memakai GraphQL publik
  AniList (pencarian tanpa login); skor dan status entri tertaut tampil
  di detail.
- Token AniList **opsional** di tab Lainnya (disimpan lokal saja, tidak
  pernah diekspor) untuk sinkron progres chapter terbaca otomatis. Tanpa
  token, tautan tetap jalan; yang tidak jalan hanya sinkron progresnya.

### Notifikasi chapter baru

- Judul online favorit bisa dicek chapter barunya lewat tombol **Cek
  chapter baru** (Perpustakaan/Lainnya) atau otomatis saat aplikasi dibuka
  bila fitur diaktifkan di Lainnya — dibatasi maks **1x per 6 jam**.
- Judul dengan chapter baru mendapat badge **Baru** di Perpustakaan dan
  notifikasi Android (izin `POST_NOTIFICATIONS` diminta saat fitur
  diaktifkan).
- **Catatan jujur:** ini bukan pemantauan latar 24 jam; pengecekan hanya
  berjalan saat aplikasi dibuka atau tombol cek ditekan.

## Fitur v0.3.0 — reader horizontal + zoom

- Tiga mode reader (vertikal, horizontal kiri-ke-kanan, horizontal
  kanan-ke-kiri gaya manga), diganti dari panel pengaturan di reader atau
  tab Lainnya; tersimpan per judul sekaligus sebagai bawaan global.
- Pinch zoom 1x–4x + pan + ketuk dua kali di mode horizontal; zona ketuk
  kiri/kanan/tengah; slider lompat halaman; posisi halaman terakhir per
  chapter tersimpan.

## Fitur v0.2.0 — baca file lokal CBZ/folder

- Tambah folder atau file CBZ/ZIP lewat pemilih file Android (SAF) dengan
  izin persisten; bisa banyak CBZ sekaligus. Tanpa izin penyimpanan luas.
- Konvensi folder: subfolder langsung = judul; di dalam judul, subfolder =
  chapter, file `.cbz`/`.zip` = chapter, gambar langsung digabung jadi
  satu chapter. Folder tanpa subfolder diperlakukan sebagai satu judul.
  Urutan chapter/halaman natural (2 sebelum 10); file tersembunyi,
  `__MACOSX`, dan non-gambar diabaikan.
- Sampul dari halaman pertama; kelola sumber (pindai ulang/hapus) tanpa
  menyentuh file asli.

## Fitur v0.1.0 — fondasi

- Perpustakaan/Jelajah/Riwayat/Lainnya, pencarian, favorit, detail +
  daftar chapter, reader vertikal, dan sampul fallback berinisial
  yang digambar Compose untuk judul tanpa sampul.

## Build

Butuh JDK 17 dan Android SDK (platform 35, build-tools 35.0.0):

```sh
gradle :app:assembleDebug
gradle :app:testDebugUnitTest
```

CI GitHub Actions (`.github/workflows/build.yml`) menjalankan unit test +
build APK debug di setiap push ke `main` dan mengunggah artifact
`zenread-native-debug-apk`.

### Signing rilis

Build release ditandatangani bila ada `keystore.properties` di root proyek
(file lokal pemilik, **tidak masuk repo** — sudah di-`.gitignore` bersama
`*.keystore`/`*.jks`):

```properties
storeFile=zenread-release.keystore
storePassword=...
keyAlias=zenread
keyPassword=...
```

Tanpa file itu, build debug dan CI tetap berjalan seperti biasa.

## Batasan & roadmap tersisa

- Ekstensi Cloudflare/pengaturan ekstensi: lihat batasan v1.1 di atas.
- Judul impor Mihon belum terhubung otomatis ke sumber bacaan.
- Notifikasi chapter baru bukan pemantauan latar.
- Belum ada: pelacakan selain AniList, unduhan latar terjadwal, sinkron
  antarperangkat, dan rilis Play Store.
