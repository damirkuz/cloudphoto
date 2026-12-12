package cloudphoto

import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.Proxy
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

class UnsupportedImage : Exception()
class DownloadFailure : Exception()

// The HTTP client connects to these exact resolved addresses. No second DNS lookup.
internal fun allowed(address: InetAddress): Boolean {
    if (address !is Inet4Address || address.isAnyLocalAddress || address.isLoopbackAddress ||
        address.isLinkLocalAddress || address.isSiteLocalAddress || address.isMulticastAddress) return false
    val (a, b, c) = address.address.map { it.toInt() and 255 }
    return a in 1..223 && !(a == 100 && b in 64..127) &&
        !(a == 192 && (b == 0 || b == 88 && c == 99)) &&
        !(a == 198 && (b in 18..19 || b == 51 && c == 100)) &&
        !(a == 203 && b == 0 && c == 113)
}

private const val LIMIT = 12 * 1024 * 1024
private val http = OkHttpClient.Builder()
    .callTimeout(12, TimeUnit.SECONDS)
    .followRedirects(false)
    .followSslRedirects(false)
    .proxy(Proxy.NO_PROXY)
    .dns(object : Dns {
        override fun lookup(hostname: String): List<InetAddress> =
            Dns.SYSTEM.lookup(hostname).filter(::allowed).ifEmpty { throw UnknownHostException() }
    }).build()

fun downloadJpeg(input: String): ByteArray {
    val url = input.toHttpUrlOrNull() ?: throw Invalid("Некорректный URL")
    if (url.username.isNotEmpty() || url.password.isNotEmpty() || url.port !in setOf(80, 443))
        throw Invalid("Недопустимый URL")
    val request = Request.Builder().url(url).build()
    try {
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw DownloadFailure()
            val body = response.body ?: throw DownloadFailure()
            val type = body.contentType()
            if (type?.type != "image" || type.subtype != "jpeg")
                throw UnsupportedImage()
            val bytes = body.byteStream().readNBytes(LIMIT + 1)
            if (bytes.size > LIMIT || bytes.size < 3 || bytes[0] != 0xff.toByte() ||
                bytes[1] != 0xd8.toByte() || bytes[2] != 0xff.toByte()) throw UnsupportedImage()
            return bytes
        }
    } catch (_: IOException) { throw DownloadFailure() }
}
