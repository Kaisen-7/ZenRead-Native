# NOTICE — atribusi pihak ketiga

ZenRead Native berlisensi MIT (lihat `LICENSE`), kecuali bagian berikut:

## Lapisan kompatibilitas ekstensi Mihon/Tachiyomi

Kode di paket berikut diadaptasi dari proyek Mihon
(<https://github.com/mihonapp/mihon>, modul `source-api` dan sebagian
`core-common`), berlisensi **Apache License 2.0**:

- `eu.kanade.tachiyomi.source.*` (Source, CatalogueSource, HttpSource,
  ParsedHttpSource, ConfigurableSource, model SManga/SChapter/Page/Filter)
- `eu.kanade.tachiyomi.network.*` (NetworkHelper, Requests,
  OkHttpExtensions, AndroidCookieJar, interceptor)
- `eu.kanade.tachiyomi.util.*`, `tachiyomi.core.common.util.lang.*`,
  `mihon.core.common.extensions.*`

Setiap file hasil adaptasi membawa header atribusi di baris pertamanya.
Teks lisensi Apache 2.0: <https://www.apache.org/licenses/LICENSE-2.0>

Adaptasi yang dilakukan antara lain: NetworkHelper tanpa Metro/DoH
(CloudflareInterceptor WebView diadaptasi dari core-common Mihon),
`Page` tanpa anotasi kotlinx-serialization,
`SChapter.ContentAccess.Scheduled` memakai `java.time.Instant`, dan
penyesuaian nullability OkHttp 4.12.

## Pustaka

- OkHttp, Okio (Apache 2.0) — Square
- Jsoup (MIT)
- RxJava 1 (Apache 2.0)
- Injekt (Apache 2.0)
- kotlinx-coroutines, kotlinx-serialization (Apache 2.0) — JetBrains
- AndroidX (Apache 2.0) — Google

## Ekstensi dan repo

Ekstensi Tachiyomi/Mihon adalah karya pihak ketiga masing-masing dan
tidak termasuk dalam repositori ini. Repo ekstensi bawaan adalah
Keiyoushi (<https://github.com/keiyoushi/extensions>), dipilih oleh
pemilik aplikasi; konten yang diakses lewat ekstensi adalah tanggung
jawab penyedia ekstensi dan penggunanya.
