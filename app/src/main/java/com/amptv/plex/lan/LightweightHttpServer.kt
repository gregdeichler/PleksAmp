package com.amptv.plex.lan

import android.util.Log
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.Locale

data class HttpRequestData(
    val method: String,
    val path: String,
    val queryParams: Map<String, String>,
    val headers: Map<String, String>,
    val body: String,
    val remoteHost: String,
)

data class HttpResponseData(
    val statusCode: Int = 200,
    val statusText: String = "OK",
    val contentType: String = "application/json; charset=utf-8",
    val headers: Map<String, String> = emptyMap(),
    val bodyBytes: ByteArray = ByteArray(0),
) {
    companion object {
        fun json(statusCode: Int, jsonBody: String): HttpResponseData {
            val text = when (statusCode) {
                200 -> "OK"
                400 -> "Bad Request"
                403 -> "Forbidden"
                404 -> "Not Found"
                429 -> "Too Many Requests"
                else -> "Error"
            }
            return HttpResponseData(
                statusCode = statusCode,
                statusText = text,
                contentType = "application/json; charset=utf-8",
                bodyBytes = jsonBody.toByteArray(Charsets.UTF_8),
            )
        }

        fun xml(xmlBody: String, headers: Map<String, String> = emptyMap()): HttpResponseData =
            HttpResponseData(
                statusCode = 200,
                statusText = "OK",
                contentType = "text/xml; charset=utf-8",
                headers = headers,
                bodyBytes = xmlBody.toByteArray(Charsets.UTF_8),
            )

        fun html(htmlBody: String): HttpResponseData =
            HttpResponseData(
                statusCode = 200,
                statusText = "OK",
                contentType = "text/html; charset=utf-8",
                bodyBytes = htmlBody.toByteArray(Charsets.UTF_8),
            )
    }
}

class LightweightHttpServer(
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(4),
    private val handler: suspend (HttpRequestData) -> HttpResponseData,
) {
    private var serverSocket: ServerSocket? = null
    private var scope: CoroutineScope? = null
    private var acceptJob: Job? = null

    @Volatile
    var boundPort: Int = -1
        private set

    fun start(preferredPorts: IntRange = 32500..32505): Int {
        if (serverSocket != null && boundPort > 0) return boundPort
        stop()

        val ss = ServerSocket().apply { reuseAddress = true }
        var chosen = -1
        for (port in preferredPorts) {
            val ok = runCatching {
                ss.bind(InetSocketAddress("0.0.0.0", port), 32)
                true
            }.getOrDefault(false)
            if (ok) {
                chosen = port
                break
            }
        }
        if (chosen <= 0) {
            runCatching { ss.close() }
            return -1
        }

        serverSocket = ss
        boundPort = chosen
        val srvScope = CoroutineScope(SupervisorJob() + dispatcher)
        scope = srvScope
        acceptJob = srvScope.launch {
            while (isActive) {
                val client = try {
                    ss.accept()
                } catch (_: Exception) {
                    break
                }
                srvScope.launch {
                    handleClient(client)
                }
            }
        }
        Log.i("PleksAmp", "LightweightHttpServer bound on 0.0.0.0:$chosen")
        return chosen
    }

    fun stop() {
        boundPort = -1
        acceptJob?.cancel()
        acceptJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        scope?.cancel()
        scope = null
    }

    private suspend fun handleClient(socket: Socket) {
        socket.use { sock ->
            runCatching {
                sock.soTimeout = 5_000
                val input = BufferedInputStream(sock.getInputStream())
                val remoteHost = sock.inetAddress?.hostAddress.orEmpty()
                val req = parseHttpRequest(input, remoteHost)
                val resp = if (req == null) {
                    HttpResponseData.json(400, """{"error":"Malformed HTTP request"}""")
                } else {
                    if (req.method == "OPTIONS") {
                        HttpResponseData(statusCode = 204, statusText = "No Content", bodyBytes = ByteArray(0))
                    } else {
                        handler(req)
                    }
                }
                writeHttpResponse(sock, resp)
            }
        }
    }

    private fun writeHttpResponse(sock: Socket, resp: HttpResponseData) {
        val out = sock.getOutputStream()
        val head = buildString {
            append("HTTP/1.1 ").append(resp.statusCode).append(' ').append(resp.statusText).append("\r\n")
            append("Content-Type: ").append(resp.contentType).append("\r\n")
            append("Content-Length: ").append(resp.bodyBytes.size).append("\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Access-Control-Allow-Headers: Content-Type, X-Party-Pin, X-Plex-Client-Identifier\r\n")
            append("Access-Control-Allow-Methods: GET, POST, OPTIONS\r\n")
            append("Connection: close\r\n")
            resp.headers.forEach { (k, v) ->
                append(k).append(": ").append(v).append("\r\n")
            }
            append("\r\n")
        }
        out.write(head.toByteArray(Charsets.US_ASCII))
        if (resp.bodyBytes.isNotEmpty()) {
            out.write(resp.bodyBytes)
        }
        out.flush()
    }

    companion object {
        fun parseHttpRequest(input: InputStream, remoteHost: String = ""): HttpRequestData? {
            val requestLine = readAsciiLine(input) ?: return null
            if (requestLine.isBlank()) return null
            val parts = requestLine.split(" ")
            if (parts.size < 2) return null
            val method = parts[0].uppercase(Locale.US)
            val rawTarget = parts[1]

            val headers = LinkedHashMap<String, String>()
            while (true) {
                val line = readAsciiLine(input) ?: break
                if (line.isEmpty()) break
                val colon = line.indexOf(':')
                if (colon > 0) {
                    val key = line.substring(0, colon).trim().lowercase(Locale.US)
                    val value = line.substring(colon + 1).trim()
                    headers[key] = value
                }
            }

            val contentLength = headers["content-length"]?.toIntOrNull()?.coerceIn(0, 262_144) ?: 0
            val body = if (contentLength > 0) {
                val buf = ByteArray(contentLength)
                var read = 0
                while (read < contentLength) {
                    val n = input.read(buf, read, contentLength - read)
                    if (n <= 0) break
                    read += n
                }
                String(buf, 0, read, Charsets.UTF_8)
            } else ""

            val qIdx = rawTarget.indexOf('?')
            val path = if (qIdx >= 0) rawTarget.substring(0, qIdx) else rawTarget
            val queryStr = if (qIdx >= 0) rawTarget.substring(qIdx + 1) else ""
            val queryParams = parseQueryString(queryStr)

            return HttpRequestData(
                method = method,
                path = path,
                queryParams = queryParams,
                headers = headers,
                body = body,
                remoteHost = remoteHost,
            )
        }

        fun parseQueryString(query: String): Map<String, String> {
            if (query.isBlank()) return emptyMap()
            val map = LinkedHashMap<String, String>()
            query.split('&').forEach { pair ->
                if (pair.isBlank()) return@forEach
                val eq = pair.indexOf('=')
                val kRaw = if (eq >= 0) pair.substring(0, eq) else pair
                val vRaw = if (eq >= 0) pair.substring(eq + 1) else ""
                val k = runCatching { URLDecoder.decode(kRaw, "UTF-8") }.getOrDefault(kRaw)
                val v = runCatching { URLDecoder.decode(vRaw, "UTF-8") }.getOrDefault(vRaw)
                if (k.isNotEmpty()) map[k] = v
            }
            return map
        }

        private fun readAsciiLine(input: InputStream): String? {
            val bytes = ByteArrayOutputStream(128)
            var prev = -1
            var count = 0
            while (count < 8192) {
                val b = input.read()
                if (b == -1) {
                    return if (bytes.size() == 0) null else bytes.toString("UTF-8").trimEnd('\r')
                }
                if (b == '\n'.code) {
                    val raw = bytes.toByteArray()
                    val len = if (prev == '\r'.code && raw.isNotEmpty()) raw.size - 1 else raw.size
                    return String(raw, 0, len, Charsets.UTF_8)
                }
                bytes.write(b)
                prev = b
                count++
            }
            return null
        }
    }
}
