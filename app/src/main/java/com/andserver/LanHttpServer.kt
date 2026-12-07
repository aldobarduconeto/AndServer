package com.andserver

import android.util.Base64
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Collections
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadFactory
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import org.json.JSONArray
import org.json.JSONObject

/**
 * Motor multi-perfil HTTP/HTTPS, WebDAV, Streaming, Galeria, Dropzone, Clipboard,
 * Chat em Tempo Real, Webhook/Mock API, Proxy HTTP/CONNECT e Monitor Prometheus.
 * Pode ser instanciado múltiplas vezes em paralelo em portas independentes.
 */
class LanHttpServer(
    override val port: Int,
    val root: File,
    override val type: String,
    val filters: Set<String>,
    val workers: Int,
    val password: String,
    val networkScope: String,
    private val tlsContext: SSLContext,
    private val certificatePem: String,
    private val appVersion: String = "1.0",
    val storageLocation: String = "internal",
    private val powerManager: DevicePowerManager? = null,
    val speedLimitBytesPerSec: Long = 0L,
    override val id: String = "srv_default",
    override val name: String = ServerProfiles.shortNameOf(type),
    val subFolder: String = "",
    val autoStart: Boolean = true,
    val useTls: Boolean = ServerProfiles.get(type).defaultTls,
    private val onConfigure: (ServerConfig) -> Unit,
    private val onExit: () -> Unit
) : ManagedServer {

    override val protocolScheme: String = if (useTls) "https" else "http"

    private val speedLimiter = SpeedLimiter(speedLimitBytesPerSec)
    private val running = AtomicBoolean(false)
    private val requests = AtomicLong(0)
    private val activeClients = AtomicInteger(0)
    private val startedAt = AtomicLong(0)
    private val bytesReceived = AtomicLong(0)
    private val bytesSent = AtomicLong(0)
    private val events = Collections.synchronizedList(mutableListOf<String>())
    private val metaDir = (root.parentFile ?: root).apply { mkdirs() }
    private val logFile = File(metaDir, "access_${id}.log")
    private val clipsFile = File(metaDir, ".andserver_clips_${id}.json")
    private val chatFile = File(metaDir, ".andserver_chat_${id}.json")
    private val openSockets = ConcurrentHashMap.newKeySet<Socket>()
    private val fileCount = AtomicInteger(0)
    private var lastFileScan = 0L

    private val effectiveWorkers = powerManager?.getOptimalWorkers(workers) ?: workers

    private val clients = ThreadPoolExecutor(
        2.coerceAtMost(effectiveWorkers),
        effectiveWorkers,
        20L,
        TimeUnit.SECONDS,
        LinkedBlockingQueue<Runnable>(256),
        ThreadFactory { task ->
            Thread(task, "AndServer-Worker-$port").apply {
                isDaemon = true
                priority = Thread.NORM_PRIORITY
            }
        }
    ).apply { allowCoreThreadTimeOut(true) }

    private val webSocketPeers = ConcurrentHashMap.newKeySet<WebSocketPeer>()
    private val webSocketToken = Base64.encodeToString(
        ByteArray(32).also { SecureRandom().nextBytes(it) },
        Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
    )
    @Volatile private var socket: ServerSocket? = null
    @Volatile private var publicIp: String? = null

    private val failedLogins = ConcurrentHashMap<String, IpBlock>()
    private val activeShares = ConcurrentHashMap<String, ShareLink>()

    // Estado especializado por instância
    private val clipboardNotes = Collections.synchronizedList(mutableListOf<ClipboardNote>())
    private val chatMessages = Collections.synchronizedList(mutableListOf<ChatMessage>())
    private val webhookCaptures = Collections.synchronizedList(mutableListOf<WebhookCapture>())
    private val mockEndpoints = ConcurrentHashMap<String, MockEndpoint>()

    init {
        root.mkdirs()
        loadPersistedClips()
        loadPersistedChat()
        refreshFileCountAsync(force = true)
    }

    override fun isRunning(): Boolean = running.get()

    private fun loadPersistedClips() {
        if (!clipsFile.isFile) return
        try {
            val arr = JSONArray(clipsFile.readText(Charsets.UTF_8))
            synchronized(clipboardNotes) {
                clipboardNotes.clear()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    clipboardNotes.add(
                        ClipboardNote(
                            id = o.optString("id"),
                            title = o.optString("title"),
                            content = o.optString("content"),
                            createdAt = o.optLong("createdAt"),
                            authorIp = o.optString("authorIp"),
                            pinned = o.optBoolean("pinned", false)
                        )
                    )
                }
            }
        } catch (_: Exception) { }
    }

    private fun persistClips() {
        try {
            val arr = JSONArray()
            synchronized(clipboardNotes) {
                clipboardNotes.forEach { n ->
                    arr.put(JSONObject().apply {
                        put("id", n.id)
                        put("title", n.title)
                        put("content", n.content)
                        put("createdAt", n.createdAt)
                        put("authorIp", n.authorIp)
                        put("pinned", n.pinned)
                    })
                }
            }
            clipsFile.writeText(arr.toString(), Charsets.UTF_8)
        } catch (_: Exception) { }
    }

    private fun loadPersistedChat() {
        if (!chatFile.isFile) return
        try {
            val arr = JSONArray(chatFile.readText(Charsets.UTF_8))
            synchronized(chatMessages) {
                chatMessages.clear()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    chatMessages.add(
                        ChatMessage(
                            id = o.optString("id"),
                            sender = o.optString("sender", "Anônimo"),
                            text = o.optString("text", ""),
                            attachmentUrl = o.optString("attachmentUrl").takeIf { it.isNotBlank() },
                            attachmentName = o.optString("attachmentName").takeIf { it.isNotBlank() },
                            timestamp = o.optLong("timestamp", System.currentTimeMillis())
                        )
                    )
                }
            }
        } catch (_: Exception) { }
    }

    private fun persistChat() {
        try {
            val arr = JSONArray()
            synchronized(chatMessages) {
                chatMessages.takeLast(200).forEach { m ->
                    arr.put(JSONObject().apply {
                        put("id", m.id)
                        put("sender", m.sender)
                        put("text", m.text)
                        put("attachmentUrl", m.attachmentUrl ?: "")
                        put("attachmentName", m.attachmentName ?: "")
                        put("timestamp", m.timestamp)
                    })
                }
            }
            chatFile.writeText(arr.toString(), Charsets.UTF_8)
        } catch (_: Exception) { }
    }

    private fun refreshFileCountAsync(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && (now - lastFileScan < 60_000)) return
        lastFileScan = now
        Thread {
            try {
                fileCount.set(root.walkTopDown().count { it.isFile })
            } catch (_: Exception) { }
        }.apply { name = "AndServer-FileScan-$port"; isDaemon = true; start() }
    }

    override fun start() {
        if (!running.compareAndSet(false, true)) return
        startedAt.set(System.currentTimeMillis())
        val scopeName = if (networkScope == "internet") "Toda a Internet" else "Rede Local (LAN)"
        log("[$name] Iniciado · ${protocolScheme.uppercase()} · perfil $type · porta $port · $scopeName")
        if (networkScope == "internet") {
            fetchPublicIp()
        }

        Thread {
            try {
                val serverListener: ServerSocket = if (useTls) {
                    (tlsContext.serverSocketFactory.createServerSocket() as SSLServerSocket).apply {
                        enabledProtocols = supportedProtocols.filter { it == "TLSv1.3" || it == "TLSv1.2" }.toTypedArray()
                    }
                } else {
                    ServerSocket()
                }
                serverListener.reuseAddress = true
                serverListener.bind(InetSocketAddress(port), 128)
                serverListener.use { listener ->
                    socket = listener
                    while (running.get()) {
                        val client = listener.accept()
                        client.tcpNoDelay = true
                        client.keepAlive = true
                        client.sendBufferSize = 64 * 1024
                        client.receiveBufferSize = 64 * 1024
                        openSockets.add(client)
                        try {
                            clients.execute { handle(client) }
                        } catch (_: RejectedExecutionException) {
                            try {
                                client.getOutputStream().write("HTTP/1.1 503 Service Unavailable\r\nRetry-After: 2\r\nConnection: close\r\nContent-Length: 0\r\n\r\n".toByteArray())
                            } catch (_: Exception) { }
                            try { client.close() } catch (_: Exception) { }
                            openSockets.remove(client)
                            log("[$name] Conexão recusada · limite de clientes atingido")
                        }
                    }
                }
            } catch (e: Exception) {
                if (running.get()) log("[$name] Falha no listener · ${e.javaClass.simpleName}")
            } finally {
                running.set(false)
                clients.shutdownNow()
                onExit()
            }
        }.apply { name = "AndServer-Accept-$port"; isDaemon = true; start() }
    }

    private fun fetchPublicIp() {
        Thread {
            try {
                val conn = java.net.URL("https://api.ipify.org").openConnection() as java.net.HttpURLConnection
                conn.connectTimeout = 4000
                conn.readTimeout = 4000
                if (conn.responseCode == 200) {
                    val ip = conn.inputStream.bufferedReader().readText().trim()
                    publicIp = ip
                    log("[$name] IP Público detectado · $ip")
                }
            } catch (_: Exception) { }
        }.apply { isDaemon = true; start() }
    }

    override fun stop() {
        running.set(false)
        try { socket?.close() } catch (_: Exception) { }
        openSockets.forEach { try { it.close() } catch (_: Exception) { } }
        openSockets.clear()
        clients.shutdownNow()
    }

    override fun snapshot(): ServerSnapshot {
        val powerProfile = powerManager?.getPowerProfileLabel() ?: ""
        val (ramTotal, _, ramUsed) = powerManager?.getRamStats() ?: Triple(0L, 0L, 0L)
        val (storageTotal, storageFree) = powerManager?.getStorageStats(root) ?: Pair(0L, 0L)
        val batteryTemp = powerManager?.batteryTempCelsius ?: 0.0f
        val blockedCount = failedLogins.count { it.value.blockedUntil > System.currentTimeMillis() }
        return ServerSnapshot(
            running = running.get(),
            port = port,
            requests = requests.get(),
            clients = activeClients.get() + clients.queue.size,
            files = fileCount.get(),
            startedAt = startedAt.get(),
            recentEvents = synchronized(events) { events.toList() },
            type = type,
            bytesReceived = bytesReceived.get(),
            bytesSent = bytesSent.get(),
            networkScope = networkScope,
            publicIp = publicIp,
            storageLocation = storageLocation,
            powerProfile = powerProfile,
            ramUsedBytes = ramUsed,
            ramTotalBytes = ramTotal,
            storageFreeBytes = storageFree,
            storageTotalBytes = storageTotal,
            batteryTemp = batteryTemp,
            blockedIpsCount = blockedCount,
            id = id,
            name = name,
            scheme = protocolScheme,
            subFolder = subFolder
        )
    }

    override fun clearBlockedIps() {
        failedLogins.clear()
        log("[$name] Escudo anti-força bruta · IPs desbloqueados")
    }

    private fun log(message: String) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        val safeMessage = message.replace("\r", " ").replace("\n", " ")
        synchronized(events) {
            events.add(0, "$time  $safeMessage")
            while (events.size > 30) events.removeAt(events.lastIndex)
            try {
                if (logFile.length() > 1024L * 1024) {
                    File(logFile.parentFile, "access_${id}.log.1").delete()
                    logFile.renameTo(File(logFile.parentFile, "access_${id}.log.1"))
                }
                logFile.appendText("$time  $safeMessage\n", Charsets.UTF_8)
            } catch (_: Exception) { }
        }
        val wsMsg = "{\"type\":\"event\",\"message\":\"${FormatUtils.escapeJson("$time  $safeMessage")}\"}"
        WebSocketHandler.broadcast(webSocketPeers, wsMsg.toByteArray(Charsets.UTF_8))
    }

    private fun allowed(name: String): Boolean = MimeTypes.isAllowedByFilter(name, filters)

    private fun isLocalOrPrivateAddress(addr: InetAddress): Boolean {
        if (addr.isLoopbackAddress || addr.isSiteLocalAddress || addr.isLinkLocalAddress || addr.isAnyLocalAddress) return true
        val host = addr.hostAddress ?: return false
        return host == "127.0.0.1" || host == "::1" || host.startsWith("192.168.") || host.startsWith("10.") ||
            (host.startsWith("172.") && try { val second = host.split(".")[1].toInt(); second in 16..31 } catch (_: Exception) { false })
    }

    private fun readFixedBody(input: BufferedInputStream, len: Int): ByteArray? {
        if (len <= 0) return ByteArray(0)
        val body = ByteArray(len)
        var readCount = 0
        while (readCount < len) {
            val r = input.read(body, readCount, len - readCount)
            if (r < 0) return null
            readCount += r
        }
        bytesReceived.addAndGet(len.toLong())
        return body
    }

    private fun handle(s: Socket) {
        activeClients.incrementAndGet()
        s.use {
            try {
                s.soTimeout = 15000
                val input = s.getInputStream().buffered()
                val output = s.getOutputStream().buffered()
                val first = input.readLineAscii(8192) ?: return
                val parts = first.split(' ')
                if (parts.size < 3 || !parts[2].startsWith("HTTP/1.")) {
                    response(output, 400, "text/plain", "Requisicao invalida")
                    return
                }
                val method = parts[0].uppercase()
                val target = parts[1]
                val headers = linkedMapOf<String, String>()
                var headerBytes = 0
                while (true) {
                    val line = input.readLineAscii(8192) ?: break
                    headerBytes += line.length
                    if (headerBytes > 32_768) {
                        response(output, 431, "text/plain", "Cabecalhos muito grandes")
                        return
                    }
                    if (line.isEmpty()) break
                    val split = line.indexOf(':')
                    if (split > 0) headers[line.substring(0, split).trim().lowercase()] = line.substring(split + 1).trim()
                }
                val contentLength = headers["content-length"]?.toLongOrNull() ?: 0L
                val isConnectMethod = method == "CONNECT"
                val isAbsoluteProxyRequest = !isConnectMethod && (target.startsWith("http://", true) || target.startsWith("https://", true))

                val rawPath = if (isAbsoluteProxyRequest) "/" else target.substringBefore('?')
                val queryPart = if (isAbsoluteProxyRequest) "" else target.substringAfter('?', "")
                val path = if (isConnectMethod || isAbsoluteProxyRequest) rawPath else try {
                    URLDecoder.decode(rawPath.replace("+", "%2B"), "UTF-8")
                } catch (_: Exception) {
                    response(output, 400, "text/plain", "Caminho invalido")
                    return
                }
                val clientIp = s.inetAddress.hostAddress ?: "desconhecido"
                val acceptsGzip = headers["accept-encoding"]?.contains("gzip", true) == true

                // 1. Verificação de Escopo de Rede (LAN vs Internet)
                if (networkScope == "local" && !isLocalOrPrivateAddress(s.inetAddress)) {
                    log("[$name] Acesso externo bloqueado (LAN) · $clientIp")
                    response(output, 403, "application/json; charset=utf-8", "{\"error\":\"Acesso restrito a rede local.\"}")
                    return
                }

                // 2. Proteção contra Força Bruta (Brute-Force Shield)
                val now = System.currentTimeMillis()
                val block = failedLogins[clientIp]
                if (block != null && block.blockedUntil > now) {
                    val remaining = (block.blockedUntil - now) / 1000
                    output.write("HTTP/1.1 429 Too Many Requests\r\nContent-Type: application/json; charset=utf-8\r\nRetry-After: $remaining\r\nConnection: close\r\n\r\n{\"error\":\"IP bloqueado temporariamente por $remaining segundos.\"}".toByteArray())
                    output.flush()
                    return
                }

                requests.incrementAndGet()
                log("[$name] $method ${if (isConnectMethod || isAbsoluteProxyRequest) target else path} · $clientIp")

                val websocketRequest = method == "GET" && path == "/ws"
                val websocketAuthorized = websocketRequest && queryParameter(target, "token") == webSocketToken
                val isShareDownload = method in setOf("GET", "HEAD") && path.startsWith("/share/") && path.length > 7
                val isQrRequest = method in setOf("GET", "HEAD") && path == "/api/qrcode"
                val isPacRequest = type == "proxy" && method in setOf("GET", "HEAD") && path == "/proxy.pac"
                val isPublicWebhookHook = type == "webhook" && path.startsWith("/hook")

                // 3. Autenticação HTTP Basic / Proxy-Authorization com proteção anti-força bruta
                if (password.isNotEmpty() && !websocketAuthorized && !isShareDownload && !isQrRequest && !isPacRequest && !isPublicWebhookHook) {
                    val authHeader = headers["authorization"] ?: headers["proxy-authorization"]
                    val isAuthed = authorized(authHeader)
                    if (!isAuthed) {
                        val entry = failedLogins.compute(clientIp) { _, existing ->
                            val b = existing ?: IpBlock()
                            b.count++
                            if (b.count >= 5) {
                                b.blockedUntil = now + (5 * 60 * 1000)
                                log("[$name] 🛡️ IP bloqueado por força bruta: $clientIp")
                            }
                            b
                        }
                        if (entry != null && entry.blockedUntil > now) {
                            output.write("HTTP/1.1 429 Too Many Requests\r\nContent-Type: application/json; charset=utf-8\r\nRetry-After: 300\r\nConnection: close\r\n\r\n{\"error\":\"Limite de tentativas excedido.\"}".toByteArray())
                            output.flush()
                            return
                        }
                        if (type == "proxy" && (isConnectMethod || isAbsoluteProxyRequest)) {
                            output.write("HTTP/1.1 407 Proxy Authentication Required\r\nProxy-Authenticate: Basic realm=\"AndServer Proxy\"\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                        } else {
                            output.write("HTTP/1.1 401 Unauthorized\r\nWWW-Authenticate: Basic realm=\"AndServer ($name)\", charset=\"UTF-8\"\r\nCache-Control: no-store\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                        }
                        output.flush()
                        return
                    } else {
                        failedLogins.remove(clientIp)
                    }
                }

                // Tratamento direto de Proxy HTTP e CONNECT
                if (type == "proxy") {
                    if (isConnectMethod) {
                        ProxyHandler.handleConnectTunnel(
                            s, input, output, target, port,
                            bytesReceived, bytesSent, speedLimiter,
                            { running.get() }, { msg -> log("[$name] $msg") }
                        )
                        return
                    }
                    if (isAbsoluteProxyRequest) {
                        ProxyHandler.handleHttpForward(
                            method, target, headers, input, contentLength, output, port,
                            bytesReceived, bytesSent, speedLimiter, { msg -> log("[$name] $msg") }
                        )
                        return
                    }
                    if (method in setOf("GET", "HEAD") && path == "/proxy.pac") {
                        val hostHeader = headers["host"] ?: "${s.localAddress.hostAddress ?: FormatUtils.getLanAddress()}:$port"
                        val pac = ProxyHandler.generatePacScript(hostHeader, port)
                        response(output, 200, "application/x-ns-proxy-autoconfig; charset=utf-8", pac, head = method == "HEAD")
                        return
                    }
                    if (method in setOf("GET", "HEAD") && path == "/fetch") {
                        val urlParam = queryParameter(target, "url").orEmpty()
                        ProxyHandler.handleHttpForward(
                            "GET", urlParam, emptyMap(), input, 0L, output, port,
                            bytesReceived, bytesSent, speedLimiter, { msg -> log("[$name] $msg") }
                        )
                        return
                    }
                }

                if (headers["transfer-encoding"]?.contains("chunked", true) == true) {
                    response(output, 501, "application/json", "{\"error\":\"Transfer-Encoding chunked nao suportado; envie Content-Length\"}")
                    return
                }
                if (headers["expect"]?.equals("100-continue", true) == true) {
                    output.write("HTTP/1.1 100 Continue\r\n\r\n".toByteArray())
                    output.flush()
                }
                if (method == "OPTIONS") {
                    output.write("HTTP/1.1 204 No Content\r\nDAV: 1, 2\r\nMS-Author-Via: DAV\r\nAccess-Control-Allow-Origin: *\r\nAccess-Control-Allow-Methods: OPTIONS, GET, HEAD, POST, PUT, PATCH, DELETE, MKCOL, PROPFIND, PROPPATCH, MOVE, COPY, LOCK, UNLOCK\r\nAccess-Control-Allow-Headers: Content-Type, Authorization, Depth, Destination\r\nAllow: OPTIONS, GET, HEAD, POST, PUT, PATCH, DELETE, MKCOL, PROPFIND, PROPPATCH, MOVE, COPY, LOCK, UNLOCK\r\nAccept-Ranges: bytes\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII))
                    output.flush()
                    return
                }
                if (method !in setOf("GET", "HEAD", "PUT", "POST", "PATCH", "DELETE", "MKCOL", "PROPFIND", "PROPPATCH", "MOVE", "COPY", "LOCK", "UNLOCK")) {
                    response(output, 405, "application/json", "{\"error\":\"Metodo HTTP nao suportado\"}")
                    return
                }

                val isHead = method == "HEAD"

                // Política estrita Write-Only da Caixa de Coleta (dropzone)
                if (type == "dropzone") {
                    val allowedInDropzone = websocketRequest || isQrRequest ||
                        (method in setOf("GET", "HEAD") && (path == "/" || path == "/index.html" || path == "/health" || path == "/api/certificate")) ||
                        (method == "PUT" && path.startsWith("/api/files/"))
                    if (!allowedInDropzone) {
                        response(output, 403, "application/json; charset=utf-8", "{\"error\":\"Modo Caixa de Coleta (Write-Only): listagem, leitura e exclusao estao bloqueadas.\"}")
                        return
                    }
                }

                // Captura de Webhooks e rotas Mock customizadas
                val matchedMock = mockEndpoints[path]
                if (matchedMock != null || path.startsWith("/hook")) {
                    val maxCapture = contentLength.coerceIn(0L, 65_536L).toInt()
                    val bodyStr = if (maxCapture > 0) {
                        String(readFixedBody(input, maxCapture) ?: ByteArray(0), Charsets.UTF_8)
                    } else ""
                    val cap = WebhookCapture(
                        id = UUID.randomUUID().toString().take(8),
                        timestamp = System.currentTimeMillis(),
                        method = method,
                        path = path,
                        query = queryPart,
                        clientIp = clientIp,
                        headers = headers.filterKeys { it != "authorization" },
                        body = bodyStr
                    )
                    synchronized(webhookCaptures) {
                        webhookCaptures.add(0, cap)
                        while (webhookCaptures.size > 100) webhookCaptures.removeAt(webhookCaptures.lastIndex)
                    }
                    WebSocketHandler.broadcast(webSocketPeers, "{\"type\":\"webhook\",\"id\":\"${cap.id}\"}".toByteArray(Charsets.UTF_8))

                    if (matchedMock != null) {
                        response(output, matchedMock.statusCode, matchedMock.contentType, matchedMock.responseBody, head = isHead, acceptGzip = acceptsGzip)
                    } else {
                        response(output, 200, "application/json; charset=utf-8", "{\"received\":true,\"id\":\"${cap.id}\",\"path\":\"${FormatUtils.escapeJson(path)}\"}", head = isHead)
                    }
                    return
                }

                val isWebDav = path.startsWith("/webdav") || path.startsWith("/drive") || (type == "drive" && method in setOf("PROPFIND", "PROPPATCH", "MKCOL", "LOCK", "UNLOCK", "MOVE", "COPY"))
                val webdavRel = if (isWebDav) path.removePrefix("/webdav/").removePrefix("/webdav").removePrefix("/drive/").removePrefix("/drive").trim('/') else null
                val apiPath = path.removePrefix("/api/files/").takeIf { path.startsWith("/api/files/") }
                val legacyUpload = path.removePrefix("/upload/").takeIf { path.startsWith("/upload/") }
                val effectiveUploadRel = apiPath ?: legacyUpload ?: webdavRel

                when {
                    websocketRequest -> {
                        val key = headers["sec-websocket-key"]
                        val validKey = try { key != null && Base64.decode(key, Base64.DEFAULT).size == 16 } catch (_: Exception) { false }
                        val connectionUpgrade = headers["connection"]?.split(',')?.any { it.trim().equals("upgrade", true) } == true
                        val validUpgrade = headers["upgrade"]?.equals("websocket", ignoreCase = true) == true
                        if (!validUpgrade || headers["sec-websocket-version"] != "13" || !connectionUpgrade || !validKey) {
                            response(output, 426, "application/json", "{\"error\":\"Handshake WebSocket RFC 6455 invalido\"}")
                        } else {
                            val accept = Base64.encodeToString(
                                MessageDigest.getInstance("SHA-1").digest((key!! + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray(Charsets.US_ASCII)),
                                Base64.NO_WRAP
                            )
                            output.write("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: $accept\r\n\r\n".toByteArray(Charsets.US_ASCII))
                            output.flush()
                            val peer = WebSocketPeer(s, output)
                            webSocketPeers.add(peer)
                            log("[$name] WebSocket conectado · $clientIp")
                            WebSocketHandler.webSocketLoop(peer, input, { running.get() }, { webSocketPeers.remove(peer) })
                        }
                    }

                    // --- ENDPOINTS DE CLIPBOARD / PASTEBIN ---
                    method in setOf("GET", "HEAD") && path == "/api/clips" -> {
                        val sorted = synchronized(clipboardNotes) {
                            clipboardNotes.sortedWith(compareByDescending<ClipboardNote> { it.pinned }.thenByDescending { it.createdAt })
                        }
                        val arr = JSONArray()
                        sorted.forEach { n ->
                            arr.put(JSONObject().apply {
                                put("id", n.id)
                                put("title", n.title)
                                put("content", n.content)
                                put("createdAt", n.createdAt)
                                put("authorIp", n.authorIp)
                                put("pinned", n.pinned)
                            })
                        }
                        response(output, 200, "application/json; charset=utf-8", arr.toString(), head = isHead, acceptGzip = acceptsGzip)
                    }
                    method == "POST" && path == "/api/clips" -> {
                        if (contentLength <= 0 || contentLength > 512 * 1024) {
                            response(output, 400, "application/json", "{\"error\":\"Texto deve ter ate 512 KB\"}")
                            return
                        }
                        val bytes = readFixedBody(input, contentLength.toInt()) ?: return
                        val json = try { JSONObject(String(bytes, Charsets.UTF_8)) } catch (_: Exception) { JSONObject() }
                        val content = json.optString("content")
                        if (content.isBlank()) {
                            response(output, 400, "application/json", "{\"error\":\"Conteudo vazio\"}")
                            return
                        }
                        val note = ClipboardNote(
                            id = UUID.randomUUID().toString().take(8),
                            title = json.optString("title").take(120),
                            content = content,
                            createdAt = System.currentTimeMillis(),
                            authorIp = clientIp,
                            pinned = json.optBoolean("pinned", false)
                        )
                        synchronized(clipboardNotes) {
                            clipboardNotes.add(0, note)
                            while (clipboardNotes.size > 200) clipboardNotes.removeAt(clipboardNotes.lastIndex)
                        }
                        persistClips()
                        WebSocketHandler.broadcast(webSocketPeers, "{\"type\":\"clip_added\",\"id\":\"${note.id}\"}".toByteArray(Charsets.UTF_8))
                        log("[$name] Novo snippet publicado · ${note.id}")
                        response(output, 201, "application/json; charset=utf-8", "{\"id\":\"${note.id}\"}")
                    }
                    method == "POST" && path.startsWith("/api/clips/") && path.endsWith("/pin") -> {
                        val cid = path.removePrefix("/api/clips/").removeSuffix("/pin").trim('/')
                        var found = false
                        synchronized(clipboardNotes) {
                            val idx = clipboardNotes.indexOfFirst { it.id == cid }
                            if (idx >= 0) {
                                val cur = clipboardNotes[idx]
                                clipboardNotes[idx] = cur.copy(pinned = !cur.pinned)
                                found = true
                            }
                        }
                        if (found) {
                            persistClips()
                            WebSocketHandler.broadcast(webSocketPeers, "{\"type\":\"clip_updated\"}".toByteArray(Charsets.UTF_8))
                            response(output, 200, "application/json", "{\"ok\":true}")
                        } else response(output, 404, "application/json", "{\"error\":\"Nao encontrado\"}")
                    }
                    method == "DELETE" && path.startsWith("/api/clips/") -> {
                        val cid = path.removePrefix("/api/clips/").trim('/')
                        val removed = synchronized(clipboardNotes) { clipboardNotes.removeAll { it.id == cid } }
                        if (removed) {
                            persistClips()
                            WebSocketHandler.broadcast(webSocketPeers, "{\"type\":\"clip_deleted\"}".toByteArray(Charsets.UTF_8))
                            response(output, 200, "application/json", "{\"deleted\":\"$cid\"}")
                        } else response(output, 404, "application/json", "{\"error\":\"Nao encontrado\"}")
                    }
                    method in setOf("GET", "HEAD") && path.startsWith("/raw/") -> {
                        val cid = path.removePrefix("/raw/").trim('/')
                        val note = synchronized(clipboardNotes) { clipboardNotes.firstOrNull { it.id == cid } }
                        if (note == null) response(output, 404, "text/plain; charset=utf-8", "Snippet nao encontrado", head = isHead)
                        else response(output, 200, "text/plain; charset=utf-8", note.content, head = isHead, acceptGzip = acceptsGzip)
                    }

                    // --- ENDPOINTS DE CHAT EM TEMPO REAL ---
                    method in setOf("GET", "HEAD") && path == "/api/chat" -> {
                        val arr = JSONArray()
                        synchronized(chatMessages) {
                            chatMessages.forEach { m ->
                                arr.put(JSONObject().apply {
                                    put("id", m.id)
                                    put("sender", m.sender)
                                    put("text", m.text)
                                    put("attachmentUrl", m.attachmentUrl ?: "")
                                    put("attachmentName", m.attachmentName ?: "")
                                    put("timestamp", m.timestamp)
                                })
                            }
                        }
                        response(output, 200, "application/json; charset=utf-8", arr.toString(), head = isHead, acceptGzip = acceptsGzip)
                    }
                    method == "POST" && path == "/api/chat" -> {
                        if (contentLength <= 0 || contentLength > 65_536) {
                            response(output, 400, "application/json", "{\"error\":\"Mensagem invalida\"}")
                            return
                        }
                        val bytes = readFixedBody(input, contentLength.toInt()) ?: return
                        val json = try { JSONObject(String(bytes, Charsets.UTF_8)) } catch (_: Exception) { JSONObject() }
                        val sender = json.optString("sender", "Anônimo").trim().take(40).ifBlank { "Anônimo" }
                        val text = json.optString("text", "").trim().take(4000)
                        val attUrl = json.optString("attachmentUrl").takeIf { it.isNotBlank() }
                        val attName = json.optString("attachmentName").takeIf { it.isNotBlank() }
                        if (text.isEmpty() && attUrl == null) {
                            response(output, 400, "application/json", "{\"error\":\"Mensagem vazia\"}")
                            return
                        }
                        val msg = ChatMessage(
                            id = UUID.randomUUID().toString().take(8),
                            sender = sender,
                            text = text,
                            attachmentUrl = attUrl,
                            attachmentName = attName
                        )
                        synchronized(chatMessages) {
                            chatMessages.add(msg)
                            while (chatMessages.size > 200) chatMessages.removeAt(0)
                        }
                        persistChat()
                        val itemJson = JSONObject().apply {
                            put("id", msg.id)
                            put("sender", msg.sender)
                            put("text", msg.text)
                            put("attachmentUrl", msg.attachmentUrl ?: "")
                            put("attachmentName", msg.attachmentName ?: "")
                            put("timestamp", msg.timestamp)
                        }
                        val wsEvent = JSONObject().put("type", "chat_message").put("item", itemJson).toString()
                        WebSocketHandler.broadcast(webSocketPeers, wsEvent.toByteArray(Charsets.UTF_8))
                        response(output, 201, "application/json; charset=utf-8", itemJson.toString())
                    }
                    method == "DELETE" && path == "/api/chat" -> {
                        synchronized(chatMessages) { chatMessages.clear() }
                        persistChat()
                        WebSocketHandler.broadcast(webSocketPeers, "{\"type\":\"chat_cleared\"}".toByteArray(Charsets.UTF_8))
                        response(output, 200, "application/json", "{\"cleared\":true}")
                    }

                    // --- ENDPOINTS DE GALERIA VISUAL ---
                    method in setOf("GET", "HEAD") && path == "/api/gallery" -> {
                        val visualExts = setOf("jpg", "jpeg", "png", "gif", "webp", "avif", "svg", "mp4", "webm", "mov")
                        val files = root.walkTopDown()
                            .filter { it.isFile && it.extension.lowercase() in visualExts && allowed(it.name) }
                            .sortedByDescending { it.lastModified() }
                            .toList()
                        val albums = linkedSetOf<String>()
                        val itemsArr = JSONArray()
                        files.forEach { f ->
                            val rel = f.relativeTo(root).invariantSeparatorsPath
                            val album = if (rel.contains('/')) rel.substringBefore('/') else "Raiz"
                            albums.add(album)
                            val isVid = MimeTypes.isVideo(f.name)
                            itemsArr.put(JSONObject().apply {
                                put("name", f.name)
                                put("path", rel)
                                put("album", album)
                                put("size", f.length())
                                put("sizeFormatted", FormatUtils.formatBytes(f.length()))
                                put("modified", f.lastModified())
                                put("isVideo", isVid)
                                put("url", "/public/${FormatUtils.urlPath(rel)}")
                                put("downloadUrl", "/files/${FormatUtils.urlPath(rel)}")
                            })
                        }
                        val payload = JSONObject()
                            .put("albums", JSONArray(albums.toList()))
                            .put("items", itemsArr)
                            .toString()
                        response(output, 200, "application/json; charset=utf-8", payload, head = isHead, acceptGzip = acceptsGzip)
                    }

                    // --- ENDPOINTS DE WEBHOOKS & MOCK API ---
                    method in setOf("GET", "HEAD") && path == "/api/webhooks" -> {
                        val arr = JSONArray()
                        synchronized(webhookCaptures) {
                            webhookCaptures.forEach { w ->
                                arr.put(JSONObject().apply {
                                    put("id", w.id)
                                    put("timestamp", w.timestamp)
                                    put("method", w.method)
                                    put("path", w.path)
                                    put("query", w.query)
                                    put("clientIp", w.clientIp)
                                    put("headers", JSONObject(w.headers))
                                    put("body", w.body)
                                })
                            }
                        }
                        response(output, 200, "application/json; charset=utf-8", arr.toString(), head = isHead, acceptGzip = acceptsGzip)
                    }
                    method == "DELETE" && path == "/api/webhooks" -> {
                        synchronized(webhookCaptures) { webhookCaptures.clear() }
                        response(output, 200, "application/json", "{\"cleared\":true}")
                    }
                    method in setOf("GET", "HEAD") && path == "/api/mocks" -> {
                        val arr = JSONArray()
                        mockEndpoints.values.forEach { m ->
                            arr.put(JSONObject().apply {
                                put("path", m.path)
                                put("method", m.method)
                                put("statusCode", m.statusCode)
                                put("contentType", m.contentType)
                                put("responseBody", m.responseBody)
                            })
                        }
                        response(output, 200, "application/json; charset=utf-8", arr.toString(), head = isHead)
                    }
                    method == "POST" && path == "/api/mocks" -> {
                        if (contentLength <= 0 || contentLength > 65_536) {
                            response(output, 400, "application/json", "{\"error\":\"Mock invalido\"}")
                            return
                        }
                        val bytes = readFixedBody(input, contentLength.toInt()) ?: return
                        val json = try { JSONObject(String(bytes, Charsets.UTF_8)) } catch (_: Exception) { JSONObject() }
                        val mPath = "/" + json.optString("path").trim().trimStart('/')
                        if (mPath == "/" || mPath.startsWith("/api/")) {
                            response(output, 400, "application/json", "{\"error\":\"Use um caminho fora de /api/\"}")
                            return
                        }
                        val mock = MockEndpoint(
                            path = mPath,
                            method = json.optString("method", "ANY"),
                            statusCode = json.optInt("statusCode", 200).coerceIn(200, 599),
                            contentType = json.optString("contentType", "application/json; charset=utf-8"),
                            responseBody = json.optString("responseBody", "{\"ok\":true}")
                        )
                        mockEndpoints[mPath] = mock
                        log("[$name] Endpoint Mock registrado · $mPath")
                        response(output, 201, "application/json", "{\"registered\":\"${FormatUtils.escapeJson(mPath)}\"}")
                    }
                    method == "DELETE" && path == "/api/mocks" -> {
                        val mPath = queryParameter(target, "path").orEmpty()
                        mockEndpoints.remove(mPath)
                        response(output, 200, "application/json", "{\"deleted\":true}")
                    }

                    // --- ENDPOINTS DE MONITORAMENTO & PROMETHEUS ---
                    method in setOf("GET", "HEAD") && path == "/api/telemetry" -> {
                        val runtime = Runtime.getRuntime()
                        val (ramTotal, ramAvail, ramUsed) = powerManager?.getRamStats() ?: Triple(0L, 0L, 0L)
                        val (storageTotal, storageFree) = powerManager?.getStorageStats(root) ?: Pair(0L, 0L)
                        val uptimeSec = ((System.currentTimeMillis() - startedAt.get()) / 1000).coerceAtLeast(0)
                        val json = JSONObject()
                            .put("serverId", id)
                            .put("serverName", name)
                            .put("type", type)
                            .put("port", port)
                            .put("device", android.os.Build.MODEL)
                            .put("manufacturer", android.os.Build.MANUFACTURER)
                            .put("android", android.os.Build.VERSION.RELEASE)
                            .put("processors", runtime.availableProcessors())
                            .put("ramTotalBytes", ramTotal)
                            .put("ramAvailableBytes", ramAvail)
                            .put("ramUsedBytes", ramUsed)
                            .put("storageTotalBytes", storageTotal)
                            .put("storageFreeBytes", storageFree)
                            .put("jvmHeapUsedBytes", runtime.totalMemory() - runtime.freeMemory())
                            .put("jvmHeapMaxBytes", runtime.maxMemory())
                            .put("batteryPercent", powerManager?.batteryPercent ?: 100)
                            .put("batteryTempCelsius", (powerManager?.batteryTempCelsius ?: 0f).toDouble())
                            .put("isCharging", powerManager?.isCharging ?: false)
                            .put("powerSaveMode", powerManager?.isPowerSaveMode ?: false)
                            .put("requests", requests.get())
                            .put("activeClients", activeClients.get() + clients.queue.size)
                            .put("bytesReceived", bytesReceived.get())
                            .put("bytesSent", bytesSent.get())
                            .put("uptimeSeconds", uptimeSec)
                            .toString()
                        response(output, 200, "application/json; charset=utf-8", json, head = isHead, acceptGzip = acceptsGzip)
                    }
                    method in setOf("GET", "HEAD") && path == "/metrics" -> {
                        val (ramTotal, _, ramUsed) = powerManager?.getRamStats() ?: Triple(0L, 0L, 0L)
                        val (storageTotal, storageFree) = powerManager?.getStorageStats(root) ?: Pair(0L, 0L)
                        val uptimeSec = ((System.currentTimeMillis() - startedAt.get()) / 1000).coerceAtLeast(0)
                        val labels = "server_id=\"${FormatUtils.escapeJson(id)}\",server_name=\"${FormatUtils.escapeJson(name)}\",type=\"$type\",port=\"$port\""
                        val prom = buildString {
                            appendLine("# HELP andserver_requests_total Total HTTP requests processed")
                            appendLine("# TYPE andserver_requests_total counter")
                            appendLine("andserver_requests_total{$labels} ${requests.get()}")
                            appendLine("# HELP andserver_active_clients Active client connections")
                            appendLine("# TYPE andserver_active_clients gauge")
                            appendLine("andserver_active_clients{$labels} ${activeClients.get() + clients.queue.size}")
                            appendLine("# HELP andserver_bytes_received_total Total bytes received")
                            appendLine("# TYPE andserver_bytes_received_total counter")
                            appendLine("andserver_bytes_received_total{$labels} ${bytesReceived.get()}")
                            appendLine("# HELP andserver_bytes_sent_total Total bytes sent")
                            appendLine("# TYPE andserver_bytes_sent_total counter")
                            appendLine("andserver_bytes_sent_total{$labels} ${bytesSent.get()}")
                            appendLine("# HELP andserver_uptime_seconds Server uptime in seconds")
                            appendLine("# TYPE andserver_uptime_seconds gauge")
                            appendLine("andserver_uptime_seconds{$labels} $uptimeSec")
                            appendLine("# HELP andserver_ram_used_bytes Device RAM used in bytes")
                            appendLine("# TYPE andserver_ram_used_bytes gauge")
                            appendLine("andserver_ram_used_bytes $ramUsed")
                            appendLine("# HELP andserver_ram_total_bytes Device RAM total in bytes")
                            appendLine("# TYPE andserver_ram_total_bytes gauge")
                            appendLine("andserver_ram_total_bytes $ramTotal")
                            appendLine("# HELP andserver_storage_free_bytes Storage free bytes")
                            appendLine("# TYPE andserver_storage_free_bytes gauge")
                            appendLine("andserver_storage_free_bytes{$labels} $storageFree")
                            appendLine("# HELP andserver_storage_total_bytes Storage total bytes")
                            appendLine("# TYPE andserver_storage_total_bytes gauge")
                            appendLine("andserver_storage_total_bytes{$labels} $storageTotal")
                            appendLine("# HELP andserver_battery_percent Device battery level percentage")
                            appendLine("# TYPE andserver_battery_percent gauge")
                            appendLine("andserver_battery_percent ${powerManager?.batteryPercent ?: 100}")
                            appendLine("# HELP andserver_battery_temp_celsius Device battery temperature in Celsius")
                            appendLine("# TYPE andserver_battery_temp_celsius gauge")
                            appendLine("andserver_battery_temp_celsius ${"%.1f".format(Locale.US, powerManager?.batteryTempCelsius ?: 0f)}")
                        }
                        response(output, 200, "text/plain; version=0.0.4; charset=utf-8", prom, head = isHead, acceptGzip = acceptsGzip)
                    }

                    isShareDownload -> {
                        val token = path.removePrefix("/share/").trim('/')
                        val share = activeShares[token]
                        if (share == null || System.currentTimeMillis() > share.expiresAt) {
                            activeShares.remove(token)
                            response(output, 410, "text/plain; charset=utf-8", "Link de compartilhamento expirado ou invalido.", head = isHead)
                        } else {
                            val file = resolvePath(share.relPath)
                            if (file == null || !file.isFile || !allowed(file.name)) {
                                response(output, 404, "text/plain", "Arquivo compartilhado nao encontrado", head = isHead)
                            } else {
                                log("[$name] Download via link temporário · ${share.relPath} · $clientIp")
                                sendFile(output, file, attachment = true, head = isHead, rangeHeader = headers["range"], ifNoneMatch = headers["if-none-match"])
                            }
                        }
                    }
                    isQrRequest -> {
                        val textParam = queryParameter(target, "text") ?: "$protocolScheme://${s.localAddress.hostAddress}:$port"
                        val svg = QrGenerator.toSvg(QrGenerator.encode(textParam))
                        response(output, 200, "image/svg+xml; charset=utf-8", svg, head = isHead, acceptGzip = acceptsGzip)
                    }
                    method in setOf("GET", "HEAD") && (path == "/api/zip" || path.startsWith("/api/zip/")) -> {
                        val queryRel = queryParameter(target, "path")?.trim('/') ?: path.removePrefix("/api/zip").trim('/')
                        val folder = if (queryRel.isEmpty()) root else resolvePath(queryRel)
                        if (folder == null || !folder.exists()) {
                            response(output, 404, "application/json", "{\"error\":\"Pasta nao encontrada\"}")
                        } else {
                            val zipName = if (folder == root) "andserver-${id}.zip" else "${folder.name}.zip"
                            output.write("HTTP/1.1 200 OK\r\nContent-Type: application/zip\r\nContent-Disposition: attachment; filename=\"$zipName\"\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII))
                            if (!isHead) {
                                powerManager?.onTransferStart()
                                try {
                                    ZipOutputStream(BufferedOutputStream(output, 64 * 1024)).use { zos ->
                                        val base = if (folder.isDirectory) folder else folder.parentFile
                                        folder.walkTopDown().filter { it.isFile && allowed(it.name) }.forEach { f ->
                                            val entryName = f.relativeTo(base).invariantSeparatorsPath
                                            zos.putNextEntry(ZipEntry(entryName))
                                            f.inputStream().use { it.copyTo(zos) }
                                            zos.closeEntry()
                                        }
                                        zos.finish()
                                    }
                                } finally {
                                    powerManager?.onTransferEnd()
                                }
                            }
                            output.flush()
                            log("[$name] Download ZIP gerado · $zipName")
                        }
                    }
                    method == "POST" && path == "/api/share" -> {
                        if (contentLength <= 0 || contentLength > 4096) {
                            response(output, 400, "application/json", "{\"error\":\"Requisicao de compartilhamento invalida\"}")
                            return
                        }
                        val body = readFixedBody(input, contentLength.toInt()) ?: return
                        val json = try { JSONObject(String(body, Charsets.UTF_8)) } catch (_: Exception) { JSONObject() }
                        val rel = json.optString("path").trim('/')
                        val hours = json.optInt("hours", 24).coerceIn(1, 168)
                        val file = resolvePath(rel)
                        if (file == null || !file.isFile || !allowed(file.name)) {
                            response(output, 404, "application/json", "{\"error\":\"Arquivo nao encontrado\"}")
                        } else {
                            val token = Base64.encodeToString(
                                ByteArray(16).also { SecureRandom().nextBytes(it) },
                                Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
                            )
                            val expiresAt = System.currentTimeMillis() + (hours.toLong() * 3600 * 1000)
                            activeShares[token] = ShareLink(rel, expiresAt)
                            log("[$name] Link temporário criado · $rel (${hours}h)")
                            response(output, 201, "application/json", "{\"token\":\"$token\",\"url\":\"/share/$token\",\"expiresAt\":$expiresAt,\"hours\":$hours}")
                        }
                    }

                    // --- ROTEAMENTO DA RAIZ (/) DE ACORDO COM O TIPO DE SERVIDOR ---
                    method in setOf("GET", "HEAD") && (path == "/" || path == "/index.html") -> {
                        when (type) {
                            "site" -> {
                                val siteIndex = File(File(root, "www"), "index.html")
                                if (siteIndex.isFile) {
                                    sendFile(output, siteIndex, attachment = false, head = isHead, rangeHeader = headers["range"], ifNoneMatch = headers["if-none-match"])
                                } else {
                                    SiteTemplateManager.ensureSiteTemplate(root)
                                    val generated = File(File(root, "www"), "index.html")
                                    if (generated.isFile) sendFile(output, generated, attachment = false, head = isHead, rangeHeader = headers["range"], ifNoneMatch = headers["if-none-match"])
                                    else response(output, 200, "text/html; charset=utf-8", WebDashboardRenderer.renderWebDashboard(type, filters, password.isNotEmpty(), networkScope, port, effectiveWorkers, publicIp, webSocketToken), head = isHead, acceptGzip = acceptsGzip)
                                }
                            }
                            "gallery" -> response(output, 200, "text/html; charset=utf-8", SpecializedWebRenderers.renderGalleryPortal(name, port), head = isHead, acceptGzip = acceptsGzip)
                            "dropzone" -> response(output, 200, "text/html; charset=utf-8", SpecializedWebRenderers.renderDropzonePortal(name, port), head = isHead, acceptGzip = acceptsGzip)
                            "clipboard" -> response(output, 200, "text/html; charset=utf-8", SpecializedWebRenderers.renderClipboardPortal(name, port, webSocketToken), head = isHead, acceptGzip = acceptsGzip)
                            "chat" -> response(output, 200, "text/html; charset=utf-8", SpecializedWebRenderers.renderChatPortal(name, port, webSocketToken), head = isHead, acceptGzip = acceptsGzip)
                            "webhook" -> response(output, 200, "text/html; charset=utf-8", SpecializedWebRenderers.renderWebhookPortal(name, port, webSocketToken), head = isHead, acceptGzip = acceptsGzip)
                            "proxy" -> response(output, 200, "text/html; charset=utf-8", SpecializedWebRenderers.renderProxyPortal(name, port, protocolScheme), head = isHead, acceptGzip = acceptsGzip)
                            "monitor" -> response(output, 200, "text/html; charset=utf-8", SpecializedWebRenderers.renderMonitorPortal(name, port), head = isHead, acceptGzip = acceptsGzip)
                            "api" -> {
                                val wantsJson = headers["accept"]?.contains("application/json", true) == true && headers["accept"]?.contains("text/html", true) != true
                                if (wantsJson) {
                                    val body = JSONObject()
                                        .put("id", id).put("name", name).put("type", type).put("port", port)
                                        .put("endpoints", JSONArray(listOf("/health", "/api/status", "/api/system", "/api/telemetry", "/api/files", "/api/media", "/metrics", "/ws")))
                                        .toString()
                                    response(output, 200, "application/json; charset=utf-8", body, head = isHead, acceptGzip = acceptsGzip)
                                } else {
                                    response(output, 200, "text/html; charset=utf-8", SpecializedWebRenderers.renderApiPortal(name, port), head = isHead, acceptGzip = acceptsGzip)
                                }
                            }
                            "files" -> response(output, 200, "text/html; charset=utf-8", SpecializedWebRenderers.renderFastFilesPortal(name, root, root, port, ::allowed), head = isHead, acceptGzip = acceptsGzip)
                            else -> response(output, 200, "text/html; charset=utf-8", WebDashboardRenderer.renderWebDashboard(type, filters, password.isNotEmpty(), networkScope, port, effectiveWorkers, publicIp, webSocketToken), head = isHead, acceptGzip = acceptsGzip)
                        }
                    }

                    method in setOf("GET", "HEAD") && path == "/health" -> response(output, 200, "application/json; charset=utf-8", "{\"status\":\"ok\",\"id\":\"${FormatUtils.escapeJson(id)}\",\"type\":\"$type\"}", head = isHead)
                    method in setOf("GET", "HEAD") && path == "/api/certificate" -> response(output, 200, "application/x-pem-file", certificatePem, head = isHead)
                    method in setOf("GET", "HEAD") && path == "/api/ws-token" -> response(output, 200, "application/json; charset=utf-8", "{\"token\":\"$webSocketToken\"}", head = isHead)
                    method in setOf("GET", "HEAD") && path == "/api/config" -> {
                        val json = JSONObject()
                            .put("id", id).put("name", name).put("type", type).put("port", port).put("workers", workers)
                            .put("filters", JSONArray(filters.toList())).put("passwordEnabled", password.isNotEmpty())
                            .put("networkScope", networkScope).put("publicIp", publicIp ?: "")
                            .put("storageLocation", storageLocation).put("subFolder", subFolder)
                            .put("tls", useTls).put("websocket", true)
                        response(output, 200, "application/json; charset=utf-8", json.toString(), head = isHead, acceptGzip = acceptsGzip)
                    }
                    method == "PUT" && path == "/api/config" -> {
                        if (contentLength < 1 || contentLength > 8192) {
                            response(output, 413, "application/json", "{\"error\":\"Configuracao deve ter ate 8 KB\"}")
                            return
                        }
                        val body = readFixedBody(input, contentLength.toInt())
                        if (body == null) {
                            response(output, 400, "application/json", "{\"error\":\"Corpo incompleto\"}")
                            return
                        }
                        try {
                            val json = JSONObject(String(body, Charsets.UTF_8))
                            val newPort = json.optInt("port", port)
                            val newType = json.optString("type", type)
                            val newWorkers = json.optInt("workers", workers)
                            val newScope = json.optString("networkScope", networkScope).takeIf { it in setOf("local", "internet") } ?: networkScope
                            val newLoc = json.optString("storageLocation", storageLocation).takeIf { it in setOf("internal", "external") } ?: storageLocation
                            val array = json.optJSONArray("filters") ?: JSONArray(filters.toList())
                            val newFilters = (0 until array.length()).map { array.getString(it) }.toSet()
                            val newPassword = json.optString("password", password)
                            if (newPort !in 1024..65535 || newType !in ServerProfiles.VALID_IDS || newWorkers !in 2..32 ||
                                newFilters.any { it !in setOf("all", "images", "documents", "audio", "video", "archives") } ||
                                (newPassword.isNotEmpty() && newPassword.length < 8)) {
                                response(output, 400, "application/json", "{\"error\":\"Revise porta, perfil, conexoes, filtros e senha\"}")
                            } else {
                                val finalFilters = if ("all" in newFilters) setOf("all") else newFilters
                                response(output, 202, "application/json", "{\"restarting\":true,\"port\":$newPort}")
                                onConfigure(
                                    ServerConfig(
                                        port = newPort,
                                        type = newType,
                                        filters = finalFilters,
                                        workers = newWorkers,
                                        password = newPassword,
                                        networkScope = newScope,
                                        storageLocation = newLoc,
                                        speedLimitBytesPerSec = speedLimitBytesPerSec,
                                        id = id,
                                        name = json.optString("name", name).ifBlank { name },
                                        subFolder = subFolder,
                                        autoStart = autoStart,
                                        useTls = if (newType != type) ServerProfiles.get(newType).defaultTls else useTls
                                    )
                                )
                            }
                        } catch (_: Exception) {
                            response(output, 400, "application/json", "{\"error\":\"JSON de configuracao invalido\"}")
                        }
                    }
                    method in setOf("GET", "HEAD") && path == "/api/update" -> {
                        val updater = GithubReleaseUpdater()
                        val check = try { updater.checkUpdate(appVersion) } catch (_: Exception) { null }
                        val json = JSONObject()
                        json.put("currentVersion", appVersion)
                        json.put("updateAvailable", check?.updateAvailable ?: false)
                        json.put("message", check?.message ?: "Não foi possível verificar atualizações no momento")
                        if (check?.latestRelease != null) {
                            val rel = check.latestRelease
                            val relObj = JSONObject()
                                .put("tag", rel.tag)
                                .put("name", rel.name)
                                .put("notes", rel.notes)
                                .put("downloadUrl", rel.downloadUrl)
                                .put("sizeBytes", rel.sizeBytes)
                                .put("publishedAt", rel.publishedAt)
                            json.put("latestRelease", relObj)
                        }
                        response(output, 200, "application/json; charset=utf-8", json.toString(), head = isHead, acceptGzip = acceptsGzip)
                    }
                    method in setOf("GET", "HEAD") && path == "/api/status" -> {
                        refreshFileCountAsync(force = false)
                        val stat = try { android.os.StatFs(root.path) } catch (_: Exception) { null }
                        val totalStorage = stat?.totalBytes ?: 0L
                        val freeStorage = stat?.availableBytes ?: 0L
                        val hostedStorage = root.walkTopDown().filter { it.isFile }.sumOf { it.length() }
                        val powerProfile = powerManager?.getPowerProfileLabel() ?: ""
                        val wsScheme = if (useTls) "wss" else "ws"
                        val body = """{"id":"${FormatUtils.escapeJson(id)}","name":"${FormatUtils.escapeJson(name)}","scheme":"$protocolScheme","websocket":"$wsScheme","type":"$type","port":$port,"networkScope":"$networkScope","storageLocation":"$storageLocation","subFolder":"${FormatUtils.escapeJson(subFolder)}","powerProfile":"${FormatUtils.escapeJson(powerProfile)}","publicIp":"${publicIp ?: ""}","requests":${requests.get()},"clients":${activeClients.get() + clients.queue.size},"files":${fileCount.get()},"bytesReceived":${bytesReceived.get()},"bytesSent":${bytesSent.get()},"uptimeSeconds":${((System.currentTimeMillis() - startedAt.get()) / 1000).coerceAtLeast(0)},"storageTotal":$totalStorage,"storageFree":$freeStorage,"storageHosted":$hostedStorage}"""
                        response(output, 200, "application/json; charset=utf-8", body, head = isHead, acceptGzip = acceptsGzip)
                    }
                    method in setOf("GET", "HEAD") && path == "/api/logs" -> {
                        val body = (try { logFile.readLines(Charsets.UTF_8).takeLast(500) } catch (_: Exception) { synchronized(events) { events.toList() } }).joinToString(",") { "\"${FormatUtils.escapeJson(it)}\"" }
                        response(output, 200, "application/json; charset=utf-8", "[$body]", head = isHead, acceptGzip = acceptsGzip)
                    }
                    method in setOf("GET", "HEAD") && path == "/api/logs.txt" -> {
                        val body = try { logFile.readText(Charsets.UTF_8) } catch (_: Exception) { "" }
                        response(output, 200, "text/plain; charset=utf-8", body, head = isHead, acceptGzip = acceptsGzip)
                    }
                    method in setOf("GET", "HEAD") && path == "/api/system" -> {
                        val runtime = Runtime.getRuntime()
                        val body = JSONObject()
                            .put("device", android.os.Build.MODEL)
                            .put("android", android.os.Build.VERSION.RELEASE)
                            .put("processors", runtime.availableProcessors())
                            .put("memoryMaxBytes", runtime.maxMemory())
                            .put("memoryFreeBytes", runtime.freeMemory())
                            .put("memoryTotalBytes", runtime.totalMemory())
                            .put("batteryPercent", powerManager?.batteryPercent ?: 100)
                            .put("isCharging", powerManager?.isCharging ?: false)
                            .put("powerSaveMode", powerManager?.isPowerSaveMode ?: false)
                            .toString()
                        response(output, 200, "application/json; charset=utf-8", body, head = isHead, acceptGzip = acceptsGzip)
                    }
                    method in setOf("GET", "HEAD") && path == "/api/files" -> {
                        val files = root.walkTopDown().drop(1).filter { it.isDirectory || (it.isFile && allowed(it.name)) }.map {
                            val rel = it.relativeTo(root).invariantSeparatorsPath
                            val url = if (it.isDirectory) "/public/${FormatUtils.urlPath(rel)}/" else "/files/${FormatUtils.urlPath(rel)}"
                            "{\"name\":\"${FormatUtils.escapeJson(rel)}\",\"directory\":${it.isDirectory},\"size\":${if (it.isFile) it.length() else 0},\"modified\":${it.lastModified()},\"url\":\"$url\"}"
                        }.toList().joinToString(",")
                        response(output, 200, "application/json; charset=utf-8", "[$files]", head = isHead, acceptGzip = acceptsGzip)
                    }
                    method == "PROPFIND" -> {
                        WebDavHandler.handlePropFind(output, path, headers["depth"] ?: "1", root, ::resolvePath, ::allowed, isHead)
                    }
                    method == "LOCK" -> {
                        WebDavHandler.handleLock(output, isHead)
                    }
                    method == "UNLOCK" -> {
                        WebDavHandler.handleUnlock(output)
                    }
                    method == "PROPPATCH" -> {
                        WebDavHandler.handlePropPatch(output, path, isHead)
                    }
                    method == "MOVE" -> {
                        WebDavHandler.handleMove(output, path, headers["destination"], ::resolvePath) { m -> log("[$name] $m") }
                    }
                    method == "COPY" -> {
                        WebDavHandler.handleCopy(output, path, headers["destination"], ::resolvePath) { m -> log("[$name] $m") }
                    }
                    method == "MKCOL" && (apiPath != null || webdavRel != null) -> {
                        val targetRel = apiPath ?: webdavRel!!
                        val dir = if (targetRel.isEmpty()) root else resolvePath(targetRel)
                        if (dir == null) response(output, 400, "application/json", "{\"error\":\"Caminho invalido\"}")
                        else if (dir.exists()) response(output, 405, "application/json", "{\"error\":\"O caminho ja existe\"}")
                        else if (!dir.mkdirs()) response(output, 500, "application/json", "{\"error\":\"Nao foi possivel criar a pasta\"}")
                        else {
                            log("[$name] Pasta criada · $targetRel")
                            response(output, 201, "application/json", "{\"created\":\"${FormatUtils.escapeJson(targetRel)}\"}")
                        }
                    }
                    method == "DELETE" && (apiPath != null || webdavRel != null) -> {
                        val targetRel = apiPath ?: webdavRel!!
                        val item = if (targetRel.isEmpty()) null else resolvePath(targetRel)
                        if (item == null || !item.exists() || item == root) {
                            response(output, 404, "application/json", "{\"error\":\"Arquivo ou pasta nao encontrado\"}")
                        } else if (!item.deleteRecursively()) {
                            response(output, 500, "application/json", "{\"error\":\"Nao foi possivel apagar\"}")
                        } else {
                            fileCount.decrementAndGet()
                            log("[$name] Removido · $targetRel")
                            response(output, 200, "application/json", "{\"deleted\":\"${FormatUtils.escapeJson(targetRel)}\"}")
                        }
                    }
                    method == "PUT" && effectiveUploadRel != null -> {
                        if (contentLength <= 0) { response(output, 411, "application/json", "{\"error\":\"Content-Length obrigatorio\"}"); return }
                        if (contentLength > 500L * 1024 * 1024) { response(output, 413, "application/json", "{\"error\":\"Limite de upload: 500 MB\"}"); return }
                        var rel = effectiveUploadRel
                        var targetFile = resolvePath(rel)
                        if (targetFile == null || rel.isBlank() || targetFile == root) { response(output, 400, "application/json", "{\"error\":\"Caminho invalido\"}"); return }
                        if (!allowed(targetFile.name)) { response(output, 415, "application/json", "{\"error\":\"Tipo de arquivo bloqueado pela configuracao\"}"); return }

                        // No modo Dropzone, preserva envios anteriores adicionando sufixo caso já exista
                        if (type == "dropzone" && targetFile.exists()) {
                            val stamp = SimpleDateFormat("HHmmss", Locale.US).format(Date())
                            val baseName = targetFile.nameWithoutExtension
                            val ext = targetFile.extension.let { if (it.isEmpty()) "" else ".$it" }
                            val parentRel = if (rel.contains('/')) rel.substringBeforeLast('/') + "/" else ""
                            rel = "${parentRel}${baseName}_$stamp$ext"
                            targetFile = resolvePath(rel) ?: targetFile
                        }

                        val parent = targetFile.parentFile
                        if (parent != null && !parent.exists() && !parent.mkdirs()) { response(output, 500, "application/json", "{\"error\":\"Nao foi possivel criar a pasta pai\"}"); return }
                        val existed = targetFile.exists()
                        val tempFile = File(targetFile.parentFile, ".${targetFile.name}.${UUID.randomUUID()}.upload")
                        powerManager?.onTransferStart()
                        try {
                            tempFile.outputStream().use { out ->
                                BufferPool.use { buffer ->
                                    var remaining = contentLength
                                    while (remaining > 0) {
                                        val read = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                                        if (read < 0) throw java.io.EOFException()
                                        out.write(buffer, 0, read)
                                        remaining -= read
                                        bytesReceived.addAndGet(read.toLong())
                                        speedLimiter.throttle(read)
                                    }
                                }
                                out.fd.sync()
                            }
                            try {
                                Files.move(tempFile.toPath(), targetFile.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                            } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                                Files.move(tempFile.toPath(), targetFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
                            }
                            if (!existed) fileCount.incrementAndGet()
                        } finally {
                            powerManager?.onTransferEnd()
                            if (tempFile.exists()) tempFile.delete()
                        }
                        log("[$name] ${if (existed) "Arquivo atualizado" else "Upload concluído"} · $rel · $contentLength B")
                        response(output, if (existed) 200 else 201, "application/json", "{\"saved\":\"${FormatUtils.escapeJson(rel)}\",\"bytes\":$contentLength}")
                    }
                    method in setOf("GET", "HEAD") && isWebDav -> {
                        val file = if (webdavRel.isNullOrEmpty()) root else resolvePath(webdavRel)
                        if (file == null) {
                            response(output, 400, "text/plain", "Caminho invalido", head = isHead)
                        } else if (file.isDirectory) {
                            if (headers["depth"] != null || headers["user-agent"]?.contains("WebDAV", ignoreCase = true) == true || headers["user-agent"]?.contains("MiniRedir", ignoreCase = true) == true) {
                                WebDavHandler.handlePropFind(output, path, headers["depth"] ?: "1", root, ::resolvePath, ::allowed, isHead)
                            } else {
                                response(output, 200, "text/html; charset=utf-8", WebDashboardRenderer.renderDirectoryPage(file, root, ::allowed), head = isHead, acceptGzip = acceptsGzip)
                            }
                        } else if (!file.isFile || !allowed(file.name)) {
                            response(output, 404, "text/plain", "Arquivo nao encontrado", head = isHead)
                        } else {
                            sendFile(output, file, attachment = false, head = isHead, rangeHeader = headers["range"], ifNoneMatch = headers["if-none-match"])
                        }
                    }
                    method in setOf("GET", "HEAD") && (path == "/stream/playlist.m3u" || path == "/playlist.m3u") -> {
                        val playlistBytes = MediaStreamHandler.generateM3uPlaylist(root, headers["host"], s.localAddress.hostAddress ?: "127.0.0.1", port, ::allowed, protocolScheme)
                        output.write("HTTP/1.1 200 OK\r\nDate: ${FormatUtils.httpDate()}\r\nContent-Type: audio/x-mpegurl; charset=utf-8\r\nContent-Disposition: inline; filename=\"andserver-streaming.m3u\"\r\nContent-Length: ${playlistBytes.size}\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII))
                        if (!isHead) output.write(playlistBytes)
                        output.flush()
                        log("[$name] Playlist M3U gerada · $clientIp")
                    }
                    method in setOf("GET", "HEAD") && path == "/api/media" -> {
                        val json = MediaStreamHandler.getMediaCatalogJson(root, ::allowed)
                        response(output, 200, "application/json; charset=utf-8", json, head = isHead, acceptGzip = acceptsGzip)
                    }
                    method in setOf("GET", "HEAD") && path.startsWith("/stream/") && path != "/stream/playlist.m3u" -> {
                        val rel = path.removePrefix("/stream/").trim('/')
                        val file = resolvePath(rel)
                        if (file == null || !file.isFile || !allowed(file.name)) {
                            response(output, 404, "text/plain", "Midia nao encontrada", head = isHead)
                        } else {
                            sendFile(output, file, attachment = false, head = isHead, rangeHeader = headers["range"], ifNoneMatch = headers["if-none-match"])
                        }
                    }
                    method in setOf("GET", "HEAD") && (path.startsWith("/files/") || path.startsWith("/public/")) -> {
                        val attachment = path.startsWith("/files/")
                        val prefix = if (attachment) "/files/" else "/public/"
                        val rel = path.removePrefix(prefix).trimEnd('/')
                        val file = if (rel.isEmpty()) root else resolvePath(rel)
                        if (file == null) {
                            response(output, 400, "text/plain", "Caminho invalido", head = isHead)
                        } else if (file.isDirectory) {
                            val index = File(file, "index.html")
                            if (type == "site" && index.isFile && allowed(index.name)) {
                                sendFile(output, index, attachment, isHead, headers["range"], headers["if-none-match"])
                            } else if (!attachment) {
                                val html = if (type == "files") {
                                    SpecializedWebRenderers.renderFastFilesPortal(name, file, root, port, ::allowed)
                                } else {
                                    WebDashboardRenderer.renderDirectoryPage(file, root, ::allowed)
                                }
                                response(output, 200, "text/html; charset=utf-8", html, head = isHead, acceptGzip = acceptsGzip)
                            } else {
                                response(output, 404, "text/plain", "Pasta sem arquivo index", head = isHead)
                            }
                        } else if (!file.isFile || !allowed(file.name)) {
                            response(output, 404, "text/plain", "Arquivo nao encontrado", head = isHead)
                        } else {
                            sendFile(output, file, attachment, isHead, headers["range"], headers["if-none-match"])
                        }
                    }
                    method in setOf("GET", "HEAD") && type == "site" -> {
                        val relPath = path.trimStart('/').ifEmpty { "index.html" }
                        val targetFile = resolvePath("www/$relPath")
                        val siteIndex = resolvePath("www/index.html")
                        when {
                            targetFile != null && targetFile.isFile && allowed(targetFile.name) -> {
                                sendFile(output, targetFile, attachment = false, head = isHead, rangeHeader = headers["range"], ifNoneMatch = headers["if-none-match"])
                            }
                            targetFile != null && targetFile.isDirectory -> {
                                val nestedIndex = File(targetFile, "index.html")
                                if (nestedIndex.isFile && allowed(nestedIndex.name)) {
                                    sendFile(output, nestedIndex, attachment = false, head = isHead, rangeHeader = headers["range"], ifNoneMatch = headers["if-none-match"])
                                } else if (siteIndex != null && siteIndex.isFile) {
                                    sendFile(output, siteIndex, attachment = false, head = isHead, rangeHeader = headers["range"], ifNoneMatch = headers["if-none-match"])
                                } else {
                                    response(output, 404, "text/html; charset=utf-8", "<h1>404 Não Encontrado</h1>", head = isHead)
                                }
                            }
                            siteIndex != null && siteIndex.isFile && !path.contains('.') -> {
                                sendFile(output, siteIndex, attachment = false, head = isHead, rangeHeader = headers["range"], ifNoneMatch = headers["if-none-match"])
                            }
                            else -> response(output, 404, "text/html; charset=utf-8", "<h1>404 Arquivo Não Encontrado</h1>", head = isHead)
                        }
                    }
                    else -> response(output, 404, "application/json; charset=utf-8", "{\"error\":\"Rota nao encontrada\"}")
                }
            } catch (e: Exception) {
                log("[$name] Falha de requisição · ${e.javaClass.simpleName}")
            } finally {
                activeClients.decrementAndGet()
                openSockets.remove(s)
            }
        }
    }

    private fun queryParameter(target: String, name: String): String? = target.substringAfter('?', "").split('&').firstNotNullOfOrNull { item ->
        val parts = item.split('=', limit = 2)
        if (parts.size == 2 && parts[0] == name) try { URLDecoder.decode(parts[1], "UTF-8") } catch (_: Exception) { null } else null
    }

    private fun authorized(header: String?): Boolean {
        if (header == null || !header.startsWith("Basic ", true)) return false
        val credentials = try { String(Base64.decode(header.substringAfter(' '), Base64.DEFAULT), Charsets.UTF_8) } catch (_: Exception) { return false }
        val supplied = credentials.substringAfter(':', "")
        return MessageDigest.isEqual(password.toByteArray(), supplied.toByteArray())
    }

    fun resolvePath(raw: String): File? {
        val relative = raw.trimStart('/')
        if (relative.isBlank() || relative.split('/').any { it == ".." || it == "." || it.isEmpty() } || relative.contains('\\') || relative.contains('\u0000')) return if (relative.isEmpty()) root else null
        val base = root.canonicalFile
        val result = File(base, relative).canonicalFile
        return result.takeIf { it.path.startsWith(base.path + File.separator) || it == base }
    }

    private fun isCompressible(type: String): Boolean =
        type.startsWith("text/") ||
            type.contains("json") ||
            type.contains("javascript") ||
            type.contains("xml") ||
            type.contains("svg")

    private fun response(out: OutputStream, code: Int, type: String, body: String, head: Boolean = false, acceptGzip: Boolean = false) {
        val rawBytes = body.toByteArray(Charsets.UTF_8)
        val shouldGzip = acceptGzip && isCompressible(type) && rawBytes.size > 256
        val (finalBytes, isGzipped) = if (shouldGzip) {
            val bos = ByteArrayOutputStream()
            GZIPOutputStream(bos).use { it.write(rawBytes) }
            val compressed = bos.toByteArray()
            if (compressed.size < rawBytes.size) Pair(compressed, true) else Pair(rawBytes, false)
        } else {
            Pair(rawBytes, false)
        }

        val label = when (code) {
            200 -> "OK"; 201 -> "Created"; 202 -> "Accepted"; 204 -> "No Content"; 400 -> "Bad Request"; 401 -> "Unauthorized"
            403 -> "Forbidden"; 404 -> "Not Found"; 405 -> "Method Not Allowed"; 407 -> "Proxy Authentication Required"
            410 -> "Gone"; 411 -> "Length Required"; 413 -> "Payload Too Large"; 415 -> "Unsupported Media Type"
            416 -> "Range Not Satisfiable"; 429 -> "Too Many Requests"; 431 -> "Request Header Fields Too Large"
            500 -> "Internal Server Error"; 502 -> "Bad Gateway"; else -> "Response"
        }
        val encodingHeader = if (isGzipped) "Content-Encoding: gzip\r\nVary: Accept-Encoding\r\n" else ""
        out.write("HTTP/1.1 $code $label\r\nDate: ${FormatUtils.httpDate()}\r\nServer: AndServer/2.0\r\nAccess-Control-Allow-Origin: *\r\nCache-Control: no-store\r\nContent-Type: $type\r\n${encodingHeader}Content-Length: ${finalBytes.size}\r\nConnection: close\r\n\r\n".toByteArray(Charsets.UTF_8))
        if (!head && code != 204) {
            out.write(finalBytes)
            bytesSent.addAndGet(finalBytes.size.toLong())
        }
        out.flush()
    }

    private fun sendFile(out: OutputStream, file: File, attachment: Boolean, head: Boolean, rangeHeader: String?, ifNoneMatch: String?) {
        powerManager?.onTransferStart()
        try {
            val size = file.length()
            val etag = "\"${size.toString(16)}-${file.lastModified().toString(16)}\""
            if (ifNoneMatch?.split(',')?.any { it.trim() == etag || it.trim() == "*" } == true) {
                out.write("HTTP/1.1 304 Not Modified\r\nDate: ${FormatUtils.httpDate()}\r\nETag: $etag\r\nCache-Control: public, max-age=0, must-revalidate\r\nConnection: close\r\n\r\n".toByteArray(Charsets.UTF_8))
                out.flush()
                return
            }
            var start = 0L
            var end = (size - 1).coerceAtLeast(0)
            var partial = false
            if (rangeHeader != null) {
                val match = Regex("bytes=(\\d*)-(\\d*)").matchEntire(rangeHeader.trim())
                if (match == null || size == 0L) {
                    out.write("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */$size\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                    out.flush()
                    return
                }
                val a = match.groupValues[1]
                val b = match.groupValues[2]
                if (a.isEmpty()) {
                    val suffix = b.toLongOrNull() ?: 0
                    start = (size - suffix.coerceAtMost(size)).coerceAtLeast(0)
                } else {
                    start = a.toLongOrNull() ?: size
                }
                end = if (b.isEmpty()) size - 1 else (b.toLongOrNull() ?: -1).coerceAtMost(size - 1)
                if (start >= size || end < start) {
                    out.write("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */$size\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                    out.flush()
                    return
                }
                partial = true
            }
            val length = if (size == 0L) 0 else end - start + 1
            val safeName = file.name.replace("\"", "_").replace("\r", "_").replace("\n", "_")
            val disposition = if (attachment) "attachment" else "inline"
            val status = if (partial) "206 Partial Content" else "200 OK"
            out.write("HTTP/1.1 $status\r\nDate: ${FormatUtils.httpDate()}\r\nServer: AndServer/2.0\r\nContent-Type: ${MimeTypes.getMimeType(file.name)}\r\nContent-Length: $length\r\nAccept-Ranges: bytes\r\nETag: $etag\r\nLast-Modified: ${FormatUtils.httpDate(file.lastModified())}\r\nCache-Control: public, max-age=0, must-revalidate\r\nContent-Disposition: $disposition; filename=\"$safeName\"; filename*=UTF-8''${FormatUtils.urlPath(file.name)}\r\n${if (partial) "Content-Range: bytes $start-$end/$size\r\n" else ""}Connection: close\r\n\r\n".toByteArray(Charsets.UTF_8))
            if (!head && length > 0) {
                RandomAccessFile(file, "r").use { raf ->
                    raf.seek(start)
                    BufferPool.use { buffer ->
                        var remaining = length
                        while (remaining > 0) {
                            val read = raf.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                            if (read < 0) break
                            out.write(buffer, 0, read)
                            bytesSent.addAndGet(read.toLong())
                            remaining -= read
                            speedLimiter.throttle(read)
                        }
                    }
                }
            }
            out.flush()
        } finally {
            powerManager?.onTransferEnd()
        }
    }
}
