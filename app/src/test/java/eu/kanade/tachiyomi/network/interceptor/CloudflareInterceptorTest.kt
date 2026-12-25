package eu.kanade.tachiyomi.network.interceptor

import eu.kanade.tachiyomi.network.AndroidCookieJar
import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.network.NetworkHelper
import id.zen.zenread.app.friendlySourceError
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import okhttp3.Call
import okhttp3.Connection
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudflareInterceptorTest {

    @Test
    fun defaultClientContainsCloudflareInterceptor() {
        val helper = NetworkHelper()
        assertTrue(helper.client.interceptors.any { it is CloudflareInterceptor })
        @Suppress("DEPRECATION")
        assertSame(helper.client, helper.cloudflareClient)
    }

    @Test
    fun detectsChallengeFromMitigatedHeader() {
        assertTrue(
            CloudflareInterceptor.isCloudflareChallenge(
                code = 403,
                cfMitigated = "challenge",
                server = "cloudflare",
                bodyPeek = null,
            ),
        )
        assertTrue(
            CloudflareInterceptor.isCloudflareChallenge(
                code = 503,
                cfMitigated = "challenge",
                server = "cloudflare-nginx",
                bodyPeek = null,
            ),
        )
        // Header resmi tanpa Server Cloudflare tidak dianggap tantangan.
        assertFalse(
            CloudflareInterceptor.isCloudflareChallenge(
                code = 403,
                cfMitigated = "challenge",
                server = "nginx",
                bodyPeek = null,
            ),
        )
    }

    @Test
    fun detectsChallengeFromBodyMarkersOn403And503() {
        val body = "<title>Just a moment...</title>" +
            "<script src=\"/cdn-cgi/challenge-platform/scripts/jsd/main.js\"></script>"
        assertTrue(
            CloudflareInterceptor.isCloudflareChallenge(403, null, "cloudflare", body),
        )
        assertTrue(
            CloudflareInterceptor.isCloudflareChallenge(
                503, null, "cloudflare", "window._cf_chl_opt = {}",
            ),
        )
        assertTrue(
            CloudflareInterceptor.isCloudflareChallenge(
                403, null, "cloudflare", "cf-chl-bypass",
            ),
        )
    }

    @Test
    fun normalResponsesAreNotChallenges() {
        // 200 dari Cloudflare adalah lalu lintas normal.
        assertFalse(
            CloudflareInterceptor.isCloudflareChallenge(
                200, null, "cloudflare", "<html>daftar chapter</html>",
            ),
        )
        // 403 Cloudflare tanpa penanda challenge (mis. blokir biasa).
        assertFalse(
            CloudflareInterceptor.isCloudflareChallenge(
                403, null, "cloudflare", "Forbidden",
            ),
        )
        // Penanda di body tapi bukan dari Cloudflare.
        assertFalse(
            CloudflareInterceptor.isCloudflareChallenge(
                403, null, "nginx", "Just a moment... challenge-platform",
            ),
        )
        assertFalse(
            CloudflareInterceptor.isCloudflareChallenge(404, null, null, null),
        )
    }

    @Test
    fun retryDecisionAllowsExactlyOneRetry() {
        assertTrue(
            CloudflareInterceptor.shouldRetryAfterSolve(
                alreadyRetried = false, challengeDetected = true, solved = true,
            ),
        )
        // Ulangan kedua tidak pernah diizinkan, walau masih tantangan.
        assertFalse(
            CloudflareInterceptor.shouldRetryAfterSolve(
                alreadyRetried = true, challengeDetected = true, solved = true,
            ),
        )
        assertFalse(
            CloudflareInterceptor.shouldRetryAfterSolve(
                alreadyRetried = false, challengeDetected = false, solved = true,
            ),
        )
        assertFalse(
            CloudflareInterceptor.shouldRetryAfterSolve(
                alreadyRetried = false, challengeDetected = true, solved = false,
            ),
        )
    }

    @Test
    fun newClearanceMustBePresentAndDifferent() {
        assertTrue(CloudflareInterceptor.isNewClearance(null, "abc"))
        assertTrue(CloudflareInterceptor.isNewClearance("lama", "baru"))
        assertFalse(CloudflareInterceptor.isNewClearance("abc", "abc"))
        assertFalse(CloudflareInterceptor.isNewClearance("abc", null))
        assertFalse(CloudflareInterceptor.isNewClearance(null, ""))
        assertFalse(CloudflareInterceptor.isNewClearance(null, null))
    }

    @Test
    fun nullContextPassesChallengeResponseThroughUntouched() {
        val request = Request.Builder().url("https://example.com/manga").build()
        val challenge = Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(403)
            .message("Forbidden")
            .header("Server", "cloudflare")
            .header("cf-mitigated", "challenge")
            .body("Just a moment...".toResponseBody("text/html".toMediaType()))
            .build()
        var proceedCount = 0
        val chain = object : Interceptor.Chain {
            override fun request(): Request = request
            override fun proceed(request: Request): Response {
                proceedCount++
                return challenge
            }
            override fun connection(): Connection? = null
            override fun call(): Call = throw UnsupportedOperationException()
            override fun connectTimeoutMillis(): Int = 0
            override fun withConnectTimeout(timeout: Int, unit: java.util.concurrent.TimeUnit) = this
            override fun readTimeoutMillis(): Int = 0
            override fun withReadTimeout(timeout: Int, unit: java.util.concurrent.TimeUnit) = this
            override fun writeTimeoutMillis(): Int = 0
            override fun withWriteTimeout(timeout: Int, unit: java.util.concurrent.TimeUnit) = this
        }

        val interceptor = CloudflareInterceptor(null, AndroidCookieJar()) { "UA-Uji" }
        assertSame(challenge, interceptor.intercept(chain))
        assertEquals(1, proceedCount)
    }

    @Test
    fun friendlySourceErrorDistinguishesKindsAndKeepsDetailSeparate() {
        val cloudflare = friendlySourceError(
            "Shinigami",
            IOException(
                "Tantangan Cloudflare belum berhasil diselesaikan. Coba lagi sebentar lagi.",
            ),
        )
        assertTrue(cloudflare.message!!.contains("Cloudflare"))

        val http = friendlySourceError("Shinigami", HttpException(503))
        assertTrue(http.message!!.contains("HTTP 503"))
        assertEquals(503, http.statusCode)
        assertTrue(http.detail!!.contains("HttpException"))

        val timeout = friendlySourceError("Shinigami", SocketTimeoutException("read timed out"))
        assertTrue(timeout.message!!.contains("timeout"))
        assertTrue(timeout.detail!!.contains("SocketTimeoutException"))

        val dns = friendlySourceError("Shinigami", UnknownHostException("api.example.com"))
        assertTrue(dns.message!!.contains("menjangkau"))
        assertTrue(dns.detail!!.contains("UnknownHostException"))

        val other = friendlySourceError("Shinigami", RuntimeException("boom xyz"))
        assertFalse(other.message!!.contains("boom xyz"))
        assertTrue(other.detail!!.contains("boom xyz"))
    }
}
