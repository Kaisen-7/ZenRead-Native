// Adapted from https://github.com/mihonapp/mihon (core-common NetworkHelper)
// Copyright The Mihon/Tachiyomi contributors, Apache License 2.0
// Versi ZenRead: tanpa Metro/DoH; cookie jar bersama, cache disk,
// User-Agent bawaan, CloudflareInterceptor (WebView), dan interceptor
// dasar dipertahankan.

package eu.kanade.tachiyomi.network

import android.content.Context
import eu.kanade.tachiyomi.network.interceptor.CloudflareInterceptor
import eu.kanade.tachiyomi.network.interceptor.UncaughtExceptionInterceptor
import eu.kanade.tachiyomi.network.interceptor.UserAgentInterceptor
import java.io.File
import java.util.concurrent.TimeUnit
import okhttp3.Cache
import okhttp3.OkHttpClient

/**
 * Penyedia klien HTTP untuk ekstensi, didaftarkan ke Injekt oleh ZenRead
 * sebelum ekstensi dimuat. Ekstensi mengaksesnya lewat
 * `network: NetworkHelper by injectLazy()` di HttpSource.
 */
class NetworkHelper(private val context: Context? = null) {

    val cookieJar = AndroidCookieJar()

    private fun clientBuilder(): OkHttpClient.Builder =
        OkHttpClient.Builder()
            .cookieJar(cookieJar)
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .callTimeout(2, TimeUnit.MINUTES)
            .apply {
                context?.let {
                    cache(Cache(File(it.cacheDir, "network_cache"), 5L * 1024 * 1024))
                }
            }
            .addInterceptor(UncaughtExceptionInterceptor())
            .addInterceptor(UserAgentInterceptor(::defaultUserAgentProvider))
            // Setelah UserAgentInterceptor agar WebView penyelesaian tantangan
            // memakai User-Agent yang sama persis dengan permintaan ulangan
            // (cf_clearance terikat User-Agent). Wajib ada di klien bawaan:
            // ekstensi keiyoushi memeriksanya dan menolak berjalan tanpanya.
            // Context null (unit test) = interceptor melewatkan permintaan.
            .addInterceptor(
                CloudflareInterceptor(context, cookieJar, ::defaultUserAgentProvider),
            )

    val client: OkHttpClient by lazy { clientBuilder().build() }

    /**
     * @deprecated Since extension-lib 1.5
     */
    @Deprecated("The regular client handles Cloudflare by default")
    @Suppress("UNUSED")
    val cloudflareClient: OkHttpClient get() = client

    fun defaultUserAgentProvider(): String =
        "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
}
