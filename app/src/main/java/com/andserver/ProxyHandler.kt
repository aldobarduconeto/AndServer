package com.andserver

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.net.URL
import java.util.concurrent.atomic.AtomicLong

/**
 * Motor de Proxy HTTP / Túnel HTTPS (CONNECT) e gerador de script PAC (Proxy Auto-Config).
 * Permite utilizar o dispositivo Android como gateway de rede para outros aparelhos na LAN/WAN.
 */
object ProxyHandler {

    private fun isLoopbackTarget(host: String, localPort: Int, targetPort: Int): Boolean {
        val h = host.trim().lowercase()
        if (h == "localhost" || h == "127.0.0.1" || h == "::1" || h == "0.0.0.0") return true
        return try {
            val addr = InetAddress.getByName(host)
            addr.isLoopbackAddress || (addr.isAnyLocalAddress && targetPort == localPort)
        } catch (_: Exception) {
            true
        }
    }

    /**
     * Gera script PAC (Proxy Auto-Config) para configuração automática em Windows, macOS, Android e iOS.
     */
    fun generatePacScript(proxyHost: String, proxyPort: Int): String {
        val cleanHost = proxyHost.substringBefore(':')
        return """
            function FindProxyForURL(url, host) {
                if (isPlainHostName(host) ||
                    shExpMatch(host, "*.local") ||
                    isInNet(dnsResolve(host), "127.0.0.0", "255.0.0.0")) {
                    return "DIRECT";
                }
                return "PROXY $cleanHost:$proxyPort; DIRECT";
            }
        """.trimIndent()
    }

    /**
     * Estabelece túnel TCP bidirecional para requisições HTTPS (método HTTP CONNECT host:port).
     */
    fun handleConnectTunnel(
        clientSocket: Socket,
        clientInput: BufferedInputStream,
        clientOutput: BufferedOutputStream,
        targetAuthority: String,
        localProxyPort: Int,
        bytesReceived: AtomicLong,
        bytesSent: AtomicLong,
        speedLimiter: SpeedLimiter,
        isRunning: () -> Boolean,
        log: (String) -> Unit
    ) {
        val host = targetAuthority.substringBefore(':').trim()
        val port = targetAuthority.substringAfter(':', "443").toIntOrNull() ?: 443

        if (host.isBlank() || port !in 1..65535 || isLoopbackTarget(host, localProxyPort, port)) {
            val msg = "HTTP/1.1 403 Forbidden\r\nContent-Type: text/plain; charset=utf-8\r\nConnection: close\r\n\r\nDestino bloqueado por seguranca (loopback)."
            clientOutput.write(msg.toByteArray(Charsets.UTF_8))
            clientOutput.flush()
            return
        }

        val upstream = Socket()
        try {
            upstream.connect(InetSocketAddress(host, port), 10_000)
            upstream.tcpNoDelay = true
            upstream.soTimeout = 60_000
            clientSocket.soTimeout = 60_000

            clientOutput.write("HTTP/1.1 200 Connection Established\r\nProxy-Agent: AndServer-Proxy\r\n\r\n".toByteArray(Charsets.US_ASCII))
            clientOutput.flush()
            log("CONNECT $host:$port · tunel estabelecido")

            val upIn = upstream.getInputStream()
            val upOut = upstream.getOutputStream()

            val upstreamToClient = Thread {
                try {
                    val buf = ByteArray(32 * 1024)
                    while (isRunning() && !upstream.isClosed && !clientSocket.isClosed) {
                        val r = upIn.read(buf)
                        if (r < 0) break
                        clientOutput.write(buf, 0, r)
                        clientOutput.flush()
                        bytesSent.addAndGet(r.toLong())
                        speedLimiter.throttle(r)
                    }
                } catch (_: Exception) {
                } finally {
                    try { clientSocket.shutdownOutput() } catch (_: Exception) { }
                }
            }.apply { isDaemon = true; name = "AndServer-ProxyPipe"; start() }

            try {
                val buf = ByteArray(32 * 1024)
                while (isRunning() && !clientSocket.isClosed && !upstream.isClosed) {
                    val r = clientInput.read(buf)
                    if (r < 0) break
                    upOut.write(buf, 0, r)
                    upOut.flush()
                    bytesReceived.addAndGet(r.toLong())
                    speedLimiter.throttle(r)
                }
            } catch (_: Exception) {
            } finally {
                try { upstream.shutdownOutput() } catch (_: Exception) { }
            }

            upstreamToClient.join(5_000)
        } catch (e: Exception) {
            try {
                val err = "HTTP/1.1 502 Bad Gateway\r\nContent-Type: text/plain; charset=utf-8\r\nConnection: close\r\n\r\nFalha ao conectar ao destino $host:$port (${e.javaClass.simpleName})."
                clientOutput.write(err.toByteArray(Charsets.UTF_8))
                clientOutput.flush()
            } catch (_: Exception) { }
        } finally {
            try { upstream.close() } catch (_: Exception) { }
        }
    }

    /**
     * Encaminha requisições HTTP absolutas (ex: GET http://exemplo.com/rota HTTP/1.1) ou via gateway /fetch?url=...
     */
    fun handleHttpForward(
        method: String,
        targetUrl: String,
        headers: Map<String, String>,
        clientInput: BufferedInputStream,
        contentLength: Long,
        clientOutput: BufferedOutputStream,
        localProxyPort: Int,
        bytesReceived: AtomicLong,
        bytesSent: AtomicLong,
        speedLimiter: SpeedLimiter,
        log: (String) -> Unit
    ) {
        val uri = try { URI(targetUrl) } catch (_: Exception) { null }
        val scheme = uri?.scheme?.lowercase()
        val host = uri?.host
        val port = if ((uri?.port ?: -1) > 0) uri!!.port else if (scheme == "https") 443 else 80

        if (uri == null || (scheme != "http" && scheme != "https") || host.isNullOrBlank() || isLoopbackTarget(host, localProxyPort, port)) {
            val msg = "{\"error\":\"URL de destino invalida ou bloqueada por seguranca\"}"
            val b = msg.toByteArray(Charsets.UTF_8)
            clientOutput.write("HTTP/1.1 400 Bad Request\r\nContent-Type: application/json; charset=utf-8\r\nContent-Length: ${b.size}\r\nConnection: close\r\n\r\n".toByteArray())
            clientOutput.write(b)
            clientOutput.flush()
            return
        }

        try {
            val conn = (URL(targetUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 10_000
                readTimeout = 20_000
                instanceFollowRedirects = false
                useCaches = false
            }

            val hopByHop = setOf("connection", "proxy-connection", "keep-alive", "proxy-authenticate", "proxy-authorization", "te", "trailers", "transfer-encoding", "upgrade", "host")
            headers.forEach { (k, v) ->
                if (k.lowercase() !in hopByHop) {
                    conn.setRequestProperty(k, v)
                }
            }

            if (contentLength > 0 && method in setOf("POST", "PUT", "PATCH")) {
                conn.doOutput = true
                val maxBody = contentLength.coerceAtMost(25L * 1024 * 1024)
                conn.setFixedLengthStreamingMode(maxBody)
                conn.outputStream.use { out ->
                    val buf = ByteArray(16 * 1024)
                    var rem = maxBody
                    while (rem > 0) {
                        val r = clientInput.read(buf, 0, minOf(buf.size.toLong(), rem).toInt())
                        if (r < 0) break
                        out.write(buf, 0, r)
                        rem -= r
                        bytesReceived.addAndGet(r.toLong())
                        speedLimiter.throttle(r)
                    }
                }
            }

            val code = conn.responseCode
            val statusMsg = conn.responseMessage ?: "OK"
            val respStream = try {
                if (code >= 400) (conn.errorStream ?: conn.inputStream) else conn.inputStream
            } catch (_: Exception) {
                conn.errorStream
            }

            val bodyBytes = respStream?.use { it.readBytes() } ?: ByteArray(0)
            val contentType = conn.contentType ?: "application/octet-stream"

            val respHeaders = StringBuilder()
            respHeaders.append("HTTP/1.1 $code $statusMsg\r\n")
            respHeaders.append("Content-Type: $contentType\r\n")
            conn.getHeaderField("Location")?.let { respHeaders.append("Location: $it\r\n") }
            respHeaders.append("Content-Length: ${bodyBytes.size}\r\n")
            respHeaders.append("Via: 1.1 AndServer-Proxy\r\n")
            respHeaders.append("Connection: close\r\n\r\n")

            clientOutput.write(respHeaders.toString().toByteArray(Charsets.UTF_8))
            if (method != "HEAD" && bodyBytes.isNotEmpty()) {
                clientOutput.write(bodyBytes)
                bytesSent.addAndGet(bodyBytes.size.toLong())
                speedLimiter.throttle(bodyBytes.size)
            }
            clientOutput.flush()
            log("PROXY $method $host -> HTTP $code (${bodyBytes.size} B)")
        } catch (e: Exception) {
            val err = "{\"error\":\"Falha ao encaminhar requisicao proxy: ${FormatUtils.escapeJson(e.javaClass.simpleName)}\"}".toByteArray(Charsets.UTF_8)
            clientOutput.write("HTTP/1.1 502 Bad Gateway\r\nContent-Type: application/json; charset=utf-8\r\nContent-Length: ${err.size}\r\nConnection: close\r\n\r\n".toByteArray())
            clientOutput.write(err)
            clientOutput.flush()
        }
    }
}
