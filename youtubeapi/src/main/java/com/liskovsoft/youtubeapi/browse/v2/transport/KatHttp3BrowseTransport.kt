package com.liskovsoft.youtubeapi.browse.v2.transport

import com.liskovsoft.sharedutils.okhttp.OkHttpManager
import com.liskovsoft.youtubeapi.app.AppService
import dev.kathttp3.DnsResolver
import dev.kathttp3.DohResolver
import dev.kathttp3.KatHttp3Client
import dev.kathttp3.KatHttp3ClientConfig
import dev.kathttp3.KatHttp3Header
import dev.kathttp3.KatHttp3Request
import dev.kathttp3.ResolvedAddress
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import okhttp3.Cookie
import okhttp3.MediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import java.io.IOException

/** Loaded reflectively only on API 26+, so older Android versions never resolve KatHttp3 classes. */
internal object KatHttp3BrowseTransport {
    private val appClient: OkHttpClient by lazy { OkHttpManager.instance().client }
    private val echResolver by lazy { DohResolver(types = emptyList()) }
    private val coroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val client: KatHttp3Client by lazy {
        val timeout = OkHttpManager.getReadTimeoutMs()
        KatHttp3Client(
            config = KatHttp3ClientConfig(
                connectTimeoutMillis = OkHttpManager.getConnectTimeoutMs(),
                requestTimeoutMillis = timeout,
                idleTimeoutMillis = timeout,
                dnsTimeoutMillis = timeout,
                handshakeTimeoutMillis = timeout,
                responseHeadersTimeoutMillis = timeout,
                readTimeoutMillis = timeout,
                writeTimeoutMillis = OkHttpManager.getWriteTimeoutMs(),
                callTimeoutMillis = timeout,
                followRedirects = true,
                enableCookies = false,
                enable0Rtt = false,
                resolver = BrowseDnsResolver(appClient, echResolver),
            ),
            applicationContext = AppService.instance().context.applicationContext,
        )
    }

    @JvmStatic
    @Throws(IOException::class)
    fun execute(request: Request, control: KatHttp3CallControl): Response {
        val requestBody = request.body()
        val body = requestBody?.let {
            val buffer = Buffer()
            it.writeTo(buffer)
            buffer.readByteArray()
        }
        val headers = toH3Headers(request, body?.size?.toLong())
        val h3Request = KatHttp3Request(
            method = request.method(),
            url = request.url().toString(),
            headers = headers,
            body = body,
        )
        val operation = coroutineScope.async { client.execute(h3Request) }
        control.attach { operation.cancel() }

        val h3Response = try {
            runBlocking { operation.await() }
        } catch (e: Exception) {
            if (e is IOException) throw e
            throw IOException("KatHttp3 Browse request failed", e)
        }

        if (!h3Response.protocol.equals("h3", ignoreCase = true)) {
            throw IOException("KatHttp3 returned an unexpected protocol")
        }

        val responseHeaders = okhttp3.Headers.Builder().apply {
            h3Response.headers.forEach { add(it.name, it.value) }
        }.build()
        val responseBody = ResponseBody.create(
            responseHeaders["Content-Type"]?.let { MediaType.parse(it) },
            h3Response.body,
        )
        val response = Response.Builder()
            .request(request)
            .protocol(Protocol.QUIC)
            .code(h3Response.status)
            .message("")
            .headers(responseHeaders)
            .body(responseBody)
            .build()

        val cookies = Cookie.parseAll(request.url(), responseHeaders)
        if (cookies.isNotEmpty()) appClient.cookieJar().saveFromResponse(request.url(), cookies)
        return response
    }

    private fun toH3Headers(request: Request, bodyLength: Long?): List<KatHttp3Header> {
        val headers = mutableListOf<KatHttp3Header>()
        val jarCookies = appClient.cookieJar().loadForRequest(request.url())
        val replaceCookieHeader = jarCookies.isNotEmpty()
        for (index in 0 until request.headers().size()) {
            val name = request.headers().name(index)
            val lowerName = name.lowercase()
            if (lowerName in HOP_BY_HOP_HEADERS || lowerName == "content-length") continue
            if (replaceCookieHeader && lowerName == "cookie") continue
            headers += KatHttp3Header(name, request.headers().value(index))
        }
        if (jarCookies.isNotEmpty()) {
            headers += KatHttp3Header("Cookie", jarCookies.joinToString("; ") { "${it.name()}=${it.value()}" })
        }
        if (bodyLength != null) headers += KatHttp3Header("Content-Length", bodyLength.toString())
        return headers
    }

    private class BrowseDnsResolver(
        private val appClient: OkHttpClient,
        private val echResolver: DohResolver,
    ) : DnsResolver {
        override fun resolve(host: String, port: Int): List<ResolvedAddress> {
            val addresses = try {
                appClient.dns().lookup(host).mapNotNull { address ->
                    address.hostAddress?.substringBefore('%')?.let { ResolvedAddress(it, port) }
                }
            } catch (_: IOException) {
                emptyList()
            }
            if (addresses.isEmpty()) return emptyList()

            val echConfig = echResolver.resolveEchConfig(host, port)
            return if (echConfig == null) addresses else addresses.map { it.copy(echConfig = echConfig) }
        }
    }

    private val HOP_BY_HOP_HEADERS = setOf(
        "connection",
        "keep-alive",
        "proxy-connection",
        "transfer-encoding",
        "upgrade",
        "host",
    )
}
