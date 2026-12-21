// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.models

import java.io.FilterInputStream
import java.io.IOException
import java.net.URI
import javax.net.ssl.HttpsURLConnection

private class HostUnavailable : IOException()

/** No user-supplied URLs, file names, headers, credentials or request bodies. */
internal object HuggingFace : ModelSource {
    // Never show signed redirect URLs, provider errors or internal paths.
    fun failure(error: Exception): String = when (error) {
        is javax.net.ssl.SSLException -> "Secure connection failed. Check the date and time or try another network."
        is java.net.SocketTimeoutException -> "Download timed out. Check your connection and try again."
        is java.net.UnknownHostException, is java.net.SocketException ->
            "Can’t reach Hugging Face. Check your connection and try again."
        is HostUnavailable -> "Model unavailable on Hugging Face. Try later or check for a DBoard update."
        else -> "Download interrupted. Check your connection and free space, then try again."
    }

    val revisions = mapOf(
        Pack.SWIPE to "futo-org/futo-swipe/resolve/0a9a44bbe4d5b8aa8d1ff579ffc40d4861ae2467",
        Pack.ULTRA to "Olicorne/parakeet-tdt-0.6b-v3-ultra-onnx/resolve/1024c48eabd5238be40858ec784ddd2c67ab0a5a",
        Pack.SMALL to "ggerganov/whisper.cpp/resolve/5359861c739e955e79d9a303bcbc70fb988958b1",
    )

    fun address(pack: Pack, part: Part): URI {
        val name = if (pack == Pack.ULTRA && part.path.endsWith(".int8.onnx")) "int8/${part.path}" else part.path
        return URI("https://huggingface.co/${revisions.getValue(pack)}/$name")
    }

    fun allowed(uri: URI): Boolean {
        val host = uri.host ?: return false
        if (uri.scheme != "https" || uri.rawUserInfo != null || uri.port !in listOf(-1, 443)) return false
        return host == "huggingface.co" || host == "cdn-lfs.huggingface.co" ||
            host == "cas-bridge.xethub.hf.co" || host == "cdn-lfs.hf.co" ||
            host == "cdn-lfs-us-1.hf.co" || host == "cdn-lfs-eu-1.hf.co" ||
            host.endsWith(".cdn.hf.co")
    }

    fun start(code: Int, range: String?, length: Long, offset: Long, size: Long): Long {
        val from = when (code) {
            200 -> 0L
            206 -> {
                if (range != "bytes $offset-${size - 1}/$size") throw IOException("Unexpected range")
                offset
            }
            else -> throw HostUnavailable()
        }
        if (length >= 0 && length != size - from) throw IOException("Unexpected content length")
        return from
    }

    override fun open(pack: Pack, part: Part, offset: Long): Body {
        var uri = address(pack, part)
        repeat(6) {
            if (!allowed(uri)) throw IOException("Unexpected model host")
            val request = uri.toURL().openConnection() as HttpsURLConnection
            var streaming = false
            try {
                request.instanceFollowRedirects = false
                request.useCaches = false
                request.connectTimeout = 15_000
                request.readTimeout = 25_000
                request.setRequestProperty("Accept-Encoding", "identity")
                request.setRequestProperty("User-Agent", "DBoard")
                if (offset > 0) request.setRequestProperty("Range", "bytes=$offset-")
                val code = request.responseCode
                if (code in listOf(301, 302, 303, 307, 308)) {
                    uri = uri.resolve(request.getHeaderField("Location") ?: throw IOException("Missing redirect"))
                    return@repeat
                }
                val from = start(code, request.getHeaderField("Content-Range"),
                    request.contentLengthLong, offset, part.bytes)
                val stream = object : FilterInputStream(request.inputStream) {
                    override fun close() {
                        try {
                            super.close()
                        } finally {
                            request.disconnect()
                        }
                    }
                }
                streaming = true
                return Body(from, stream)
            } finally {
                if (!streaming) request.disconnect()
            }
        }
        throw IOException("Too many redirects")
    }
}
