// Adapted from https://github.com/mihonapp/mihon (core-common
// CloudflareInterceptor + WebViewInterceptor)
// Copyright The Mihon/Tachiyomi contributors, Apache License 2.0
// Versi ZenRead: tanpa androidx.webkit/Metro/i18n; deteksi diperluas ke
// 403/503 berpenanda challenge di body, pesan galat Bahasa Indonesia,
// dan polling cookie cf_clearance selain onPageFinished. Lihat NOTICE.md.

package eu.kanade.tachiyomi.network.interceptor

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.net.http.SslError
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import eu.kanade.tachiyomi.network.AndroidCookieJar
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response

/**
 * Menangani tantangan Cloudflare ("Just a moment…") untuk klien bawaan
 * [eu.kanade.tachiyomi.network.NetworkHelper]. Ekstensi keiyoushi memeriksa
 * keberadaan kelas ini di klien bawaan dan menolak berjalan tanpanya.
 *
 * Alur: respons yang terdeteksi sebagai tantangan diselesaikan sekali lewat
 * WebView tersembunyi di main thread (cookie bersama lewat [AndroidCookieJar],
 * User-Agent sama dengan permintaan), lalu permintaan diulang tepat sekali.
 * Respons hasil ulangan dikembalikan apa adanya — tidak ada loop. Bila
 * tantangan gagal/timeout/butuh interaksi manusia, dilempar [IOException]
 * berpesan ramah, bukan crash.
 *
 * [context] null (mis. unit test JVM) berarti interceptor melewatkan semua
 * permintaan apa adanya.
 */
class CloudflareInterceptor(
    private val context: Context?,
    private val cookieJar: AndroidCookieJar,
    private val defaultUserAgentProvider: () -> String,
) : Interceptor {

    // Permintaan ke host yang sama berbagi kunci: yang pertama menyelesaikan
    // tantangan di bawah kunci tulis, yang lain menunggu lalu memakai cookie
    // cf_clearance yang baru, bukan membuka WebView masing-masing.
    private val hostLocks = ConcurrentHashMap<String, ReentrantReadWriteLock>()

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (context == null) return chain.proceed(request)

        val lock = hostLocks.computeIfAbsent(request.url.host) { ReentrantReadWriteLock() }

        // Kunci baca bersama selama permintaan pertama: permintaan normal ke
        // host yang sama tetap paralel. Kunci dilepas sebelum kunci tulis
        // diambil agar tidak deadlock upgrade.
        val (response, previousClearance) = lock.read {
            val first = chain.proceed(request)
            if (!isChallengeResponse(first)) return first
            first to clearance(request.url)
        }

        var retried = false
        var responseClosed = false
        var solved = false
        lock.write {
            if (isNewClearance(previousClearance, clearance(request.url))) {
                // Permintaan lain sudah menyelesaikan tantangan saat yang ini menunggu.
                solved = true
            } else {
                response.close()
                responseClosed = true
                // Melempar IOException ramah bila gagal/timeout/interaktif.
                solveWithWebView(request, previousClearance)
                solved = true
            }
        }

        return if (shouldRetryAfterSolve(retried, challengeDetected = true, solved = solved)) {
            retried = true
            if (!responseClosed) response.close()
            // Tepat satu ulangan; hasilnya dikembalikan apa adanya walau
            // ternyata masih tantangan.
            chain.proceed(request)
        } else {
            response
        }
    }

    private fun isChallengeResponse(response: Response): Boolean {
        val server = response.header("Server")
        val mitigated = response.header("cf-mitigated")
        if (isCloudflareChallenge(response.code, mitigated, server, bodyPeek = null)) {
            return true
        }
        // Jalur body hanya untuk 403/503 dari Cloudflare; peek tidak
        // mengonsumsi body respons asli.
        if ((response.code == 403 || response.code == 503) && isCloudflareServer(server)) {
            val peek = runCatching { response.peekBody(BODY_PEEK_BYTES).string() }.getOrNull()
            return isCloudflareChallenge(response.code, mitigated, server, peek)
        }
        return false
    }

    private fun clearance(url: HttpUrl): String? =
        runCatching { cookieJar.get(url) }.getOrNull()
            ?.firstOrNull { it.name == CLEARANCE_COOKIE }?.value

    /**
     * Selesaikan tantangan lewat WebView tersembunyi dan tunggu cookie
     * cf_clearance baru. Dipanggil dari thread OkHttp (bukan main thread);
     * WebView dibuat/dihancurkan di main thread.
     */
    @SuppressLint("SetJavaScriptEnabled")
    private fun solveWithWebView(originalRequest: Request, previousClearance: String?) {
        val appContext = context ?: return
        if (Looper.myLooper() == Looper.getMainLooper()) {
            // Menunggu di main thread akan membekukan WebView yang justru
            // harus menyelesaikan tantangan.
            throw IOException(
                "Tantangan Cloudflare belum bisa diselesaikan dari thread utama. Coba lagi.",
            )
        }

        // Buang clearance lama agar cookie yang muncul sesudah ini pasti baru.
        runCatching {
            cookieJar.remove(originalRequest.url, listOf(CLEARANCE_COOKIE), 0)
            CookieManager.getInstance().flush()
        }

        // WebView hanya bisa memuat halaman dengan GET; clearance berlaku
        // untuk seluruh situs, jadi permintaan non-GET diselesaikan di root.
        val challengeUrl = if (originalRequest.method == "GET") {
            originalRequest.url.toString()
        } else {
            originalRequest.url.newBuilder()
                .encodedPath("/").query(null).fragment(null).build().toString()
        }
        val userAgent = originalRequest.header("User-Agent")
            ?.takeIf { it.isNotBlank() } ?: defaultUserAgentProvider()
        val extraHeaders = buildMap {
            originalRequest.header("Referer")?.let { put("Referer", it) }
            originalRequest.header("Accept-Language")?.let { put("Accept-Language", it) }
        }

        val latch = CountDownLatch(1)
        val bypassed = AtomicBoolean(false)
        val failure = AtomicReference<String?>(null)
        val challengeFound = AtomicBoolean(false)
        val graceScheduled = AtomicBoolean(false)
        val renderProcessGone = AtomicBoolean(false)
        val webViewRef = AtomicReference<WebView?>(null)
        val mainHandler = Handler(Looper.getMainLooper())

        fun fail(kind: String) {
            if (failure.compareAndSet(null, kind)) latch.countDown()
        }

        fun checkCleared() {
            if (isNewClearance(previousClearance, clearance(originalRequest.url))) {
                bypassed.set(true)
                latch.countDown()
            }
        }

        mainHandler.post {
            try {
                val webView = WebView(appContext).apply {
                    with(settings) {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        useWideViewPort = true
                        loadWithOverviewMode = true
                        cacheMode = WebSettings.LOAD_DEFAULT
                        setSupportMultipleWindows(true)
                        setSupportZoom(true)
                        builtInZoomControls = true
                        displayZoomControls = false
                        if (userAgent.isNotBlank()) userAgentString = userAgent
                    }
                }
                CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)
                webViewRef.set(webView)

                // Jembatan peristiwa tantangan Cloudflare (pola Mihon):
                // halaman tantangan mem-postMessage {source:"cloudflare-challenge",
                // event:"interactiveBegin"|"fail"}; skrip pendengar meneruskannya
                // ke sini agar tantangan interaktif gagal cepat, bukan timeout.
                webView.addJavascriptInterface(
                    object {
                        @Suppress("unused")
                        @JavascriptInterface
                        fun postMessage(event: String) {
                            when (event) {
                                "interactiveBegin" -> fail(FAIL_INTERACTIVE)
                                "fail" -> fail(FAIL_CHALLENGE)
                            }
                        }
                    },
                    BRIDGE_NAME,
                )

                webView.webViewClient = object : WebViewClient() {
                    override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                        view.evaluateJavascript(LISTENER_SCRIPT, null)
                    }

                    override fun onPageFinished(view: WebView, url: String?) {
                        view.evaluateJavascript(LISTENER_SCRIPT, null)
                        checkCleared()
                        if (bypassed.get() || challengeFound.get() || failure.get() != null) return
                        // Halaman selesai tanpa penanda tantangan dan tanpa
                        // clearance: beri tenggang singkat untuk JS/redirect,
                        // lalu gagal cepat alih-alih menunggu timeout penuh.
                        view.evaluateJavascript(
                            "(function(){return (document.title||'')+'\\n'+document.documentElement.innerHTML.slice(0,200000)})()",
                        ) { raw ->
                            val html = raw.orEmpty().lowercase()
                            if (CHALLENGE_MARKERS.any { it in html }) {
                                challengeFound.set(true)
                            } else if (graceScheduled.compareAndSet(false, true)) {
                                mainHandler.postDelayed(
                                    {
                                        checkCleared()
                                        if (!bypassed.get() && !challengeFound.get()) {
                                            fail(FAIL_NO_CHALLENGE)
                                        }
                                    },
                                    NO_CHALLENGE_GRACE_MS,
                                )
                            }
                        }
                    }

                    override fun onReceivedHttpError(
                        view: WebView?,
                        request: WebResourceRequest?,
                        errorResponse: WebResourceResponse?,
                    ) {
                        if (request?.isForMainFrame == true &&
                            errorResponse?.responseHeaders?.get("cf-mitigated") == "challenge"
                        ) {
                            challengeFound.set(true)
                        }
                    }

                    override fun onReceivedError(
                        view: WebView?,
                        request: WebResourceRequest?,
                        error: WebResourceError?,
                    ) {
                        if (request?.isForMainFrame == true) fail(FAIL_NETWORK)
                    }

                    override fun onReceivedSslError(
                        view: WebView?,
                        handler: SslErrorHandler?,
                        error: SslError?,
                    ) {
                        handler?.cancel()
                        fail(FAIL_NETWORK)
                    }

                    override fun onRenderProcessGone(
                        view: WebView,
                        detail: RenderProcessGoneDetail,
                    ): Boolean {
                        // Tanpa penanganan ini proses aplikasi ikut mati.
                        renderProcessGone.set(true)
                        fail(FAIL_RENDER_GONE)
                        return true
                    }
                }

                webView.loadUrl(challengeUrl, extraHeaders)
            } catch (e: Exception) {
                // Mis. WebView tidak tersedia/baru diperbarui di perangkat.
                fail(FAIL_WEBVIEW)
            }
        }

        // Tunggu maks ~30 detik; polling cookie menangkap clearance yang
        // terpasang tanpa onPageFinished (mis. lewat redirect JS).
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(SOLVE_TIMEOUT_SECONDS)
        while (true) {
            if (latch.await(POLL_INTERVAL_MS, TimeUnit.MILLISECONDS)) break
            checkCleared()
            if (bypassed.get() || failure.get() != null) break
            if (System.nanoTime() >= deadline) break
        }
        checkCleared()

        mainHandler.post {
            webViewRef.get()?.run {
                if (!renderProcessGone.get()) {
                    runCatching { removeJavascriptInterface(BRIDGE_NAME) }
                    runCatching { stopLoading() }
                }
                runCatching { destroy() }
            }
        }

        if (!bypassed.get()) {
            // Clearance dari tantangan gagal hanya akan ditolak lagi.
            runCatching {
                cookieJar.remove(originalRequest.url, listOf(CLEARANCE_COOKIE), 0)
                CookieManager.getInstance().flush()
            }
            throw IOException(failureMessage(failure.get()))
        }
        runCatching { CookieManager.getInstance().flush() }
    }

    companion object {
        private const val CLEARANCE_COOKIE = "cf_clearance"
        private const val BRIDGE_NAME = "zenreadCf"
        private const val BODY_PEEK_BYTES = 64L * 1024
        private const val SOLVE_TIMEOUT_SECONDS = 30L
        private const val POLL_INTERVAL_MS = 500L
        private const val NO_CHALLENGE_GRACE_MS = 6_000L

        private const val FAIL_INTERACTIVE = "interactive"
        private const val FAIL_CHALLENGE = "challenge-failed"
        private const val FAIL_NO_CHALLENGE = "no-challenge"
        private const val FAIL_NETWORK = "network"
        private const val FAIL_RENDER_GONE = "render-gone"
        private const val FAIL_WEBVIEW = "webview-unavailable"

        private val CLOUDFLARE_SERVERS = setOf("cloudflare", "cloudflare-nginx")

        /** Penanda halaman tantangan di body (huruf kecil). */
        internal val CHALLENGE_MARKERS = listOf(
            "challenge-platform",
            "cf-chl",
            "_cf_chl_opt",
            "just a moment",
        )

        private val LISTENER_SCRIPT = """
            addEventListener("message", ({data}) => {
                if (data?.source === "cloudflare-challenge" && typeof $BRIDGE_NAME !== "undefined") {
                    $BRIDGE_NAME.postMessage(data.event);
                }
            })
        """.trimIndent()

        internal fun isCloudflareServer(server: String?): Boolean =
            server?.trim()?.lowercase() in CLOUDFLARE_SERVERS

        /**
         * Deteksi murni tantangan Cloudflare dari fixture header/body:
         * jalur resmi cf-mitigated=challenge + Server Cloudflare, atau
         * 403/503 dari Cloudflare yang bodynya memuat penanda challenge.
         */
        internal fun isCloudflareChallenge(
            code: Int,
            cfMitigated: String?,
            server: String?,
            bodyPeek: String?,
        ): Boolean {
            if (!isCloudflareServer(server)) return false
            if (cfMitigated?.trim().equals("challenge", ignoreCase = true)) return true
            if (code != 403 && code != 503) return false
            val body = bodyPeek?.lowercase() ?: return false
            return CHALLENGE_MARKERS.any { it in body }
        }

        /** Clearance dianggap baru bila ada dan berbeda dari sebelumnya. */
        internal fun isNewClearance(previous: String?, current: String?): Boolean =
            !current.isNullOrBlank() && current != previous

        /**
         * Keputusan ulangan: hanya setelah tantangan terdeteksi dan berhasil
         * diselesaikan, dan hanya sekali — respons ulangan tidak pernah
         * memicu penyelesaian kedua.
         */
        internal fun shouldRetryAfterSolve(
            alreadyRetried: Boolean,
            challengeDetected: Boolean,
            solved: Boolean,
        ): Boolean = challengeDetected && solved && !alreadyRetried

        internal fun failureMessage(kind: String?): String = when (kind) {
            FAIL_INTERACTIVE ->
                "Situs meminta verifikasi Cloudflare interaktif yang belum bisa " +
                    "diselesaikan otomatis di ZenRead. Buka situsnya di browser, " +
                    "selesaikan verifikasinya, lalu coba lagi."
            FAIL_WEBVIEW, FAIL_RENDER_GONE ->
                "Tantangan Cloudflare belum berhasil diselesaikan karena WebView " +
                    "perangkat bermasalah. Perbarui Android System WebView lalu coba lagi."
            FAIL_NETWORK ->
                "Tantangan Cloudflare belum berhasil diselesaikan karena koneksi " +
                    "ke situs terputus. Periksa internet lalu coba lagi."
            else ->
                "Tantangan Cloudflare belum berhasil diselesaikan. Coba lagi sebentar lagi."
        }
    }
}
