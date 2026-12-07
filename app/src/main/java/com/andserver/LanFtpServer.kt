package com.andserver

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Collections
import java.util.Date
import java.util.Locale
import java.util.TimeZone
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

/**
 * Servidor FTP Nativo (RFC 959 / RFC 2428 / RFC 3659) em Kotlin puro sem bibliotecas externas.
 * Compatível com Windows Explorer, FileZilla, WinSCP, macOS Finder, Cyberduck, gerenciadores Android e cURL.
 * Suporta Modo Passivo (PASV e EPSV), retomada de downloads (REST), UTF-8, MLSD, SpeedLimiter e Escudo Anti-Força Bruta.
 */
class LanFtpServer(
    override val id: String,
    override val name: String,
    override val port: Int,
    val root: File,
    val filters: Set<String>,
    val workers: Int,
    val password: String,
    val networkScope: String,
    val storageLocation: String = "internal",
    val subFolder: String = "",
    private val powerManager: DevicePowerManager? = null,
    val speedLimitBytesPerSec: Long = 0L,
    private val onExit: () -> Unit = {}
) : ManagedServer {

    override val type: String = "ftp"
    override val protocolScheme: String = "ftp"

    private val speedLimiter = SpeedLimiter(speedLimitBytesPerSec)
    private val running = AtomicBoolean(false)
    private val requests = AtomicLong(0)
    private val activeClients = AtomicInteger(0)
    private val startedAt = AtomicLong(0)
    private val bytesReceived = AtomicLong(0)
    private val bytesSent = AtomicLong(0)
    private val events = Collections.synchronizedList(mutableListOf<String>())
    private val openSockets = ConcurrentHashMap.newKeySet<Socket>()
    private val fileCount = AtomicInteger(0)
    private val failedLogins = ConcurrentHashMap<String, IpBlock>()

    @Volatile private var listenerSocket: ServerSocket? = null
    @Volatile private var publicIp: String? = null

    private val effectiveWorkers = powerManager?.getOptimalWorkers(workers) ?: workers

    private val pool = ThreadPoolExecutor(
        2.coerceAtMost(effectiveWorkers),
        effectiveWorkers,
        20L,
        TimeUnit.SECONDS,
        LinkedBlockingQueue<Runnable>(128),
        ThreadFactory { task ->
            Thread(task, "AndServer-FTP-$port").apply {
                isDaemon = true
                priority = Thread.NORM_PRIORITY
            }
        }
    ).apply { allowCoreThreadTimeOut(true) }

    init {
        refreshFileCountAsync()
    }

    private fun refreshFileCountAsync() {
        Thread {
            try {
                fileCount.set(root.walkTopDown().count { it.isFile })
            } catch (_: Exception) { }
        }.apply { name = "AndServer-FTP-Scan-$port"; isDaemon = true; start() }
    }

    override fun isRunning(): Boolean = running.get()

    override fun start() {
        if (!running.compareAndSet(false, true)) return
        startedAt.set(System.currentTimeMillis())
        val scopeLabel = if (networkScope == "internet") "Internet (WAN)" else "Rede Local (LAN)"
        log("[$name] Servidor FTP iniciado · porta $port · $scopeLabel")
        if (networkScope == "internet") fetchPublicIp()

        Thread {
            try {
                val srv = ServerSocket()
                srv.reuseAddress = true
                srv.bind(InetSocketAddress(port), 64)
                srv.use { listener ->
                    listenerSocket = listener
                    while (running.get()) {
                        val client = listener.accept()
                        client.tcpNoDelay = true
                        client.keepAlive = true
                        openSockets.add(client)
                        try {
                            pool.execute { handleSession(client) }
                        } catch (_: RejectedExecutionException) {
                            try {
                                client.getOutputStream().write("421 Limite de conexoes FTP atingido.\r\n".toByteArray(Charsets.UTF_8))
                            } catch (_: Exception) { }
                            try { client.close() } catch (_: Exception) { }
                            openSockets.remove(client)
                        }
                    }
                }
            } catch (e: Exception) {
                if (running.get()) log("[$name] Falha no listener FTP · ${e.javaClass.simpleName}")
            } finally {
                running.set(false)
                pool.shutdownNow()
                onExit()
            }
        }.apply { name = "AndServer-FTP-Accept-$port"; isDaemon = true; start() }
    }

    override fun stop() {
        running.set(false)
        try { listenerSocket?.close() } catch (_: Exception) { }
        openSockets.forEach { try { it.close() } catch (_: Exception) { } }
        openSockets.clear()
        pool.shutdownNow()
    }

    override fun clearBlockedIps() {
        failedLogins.clear()
        log("[$name] Escudo FTP · IPs desbloqueados")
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
            clients = activeClients.get() + pool.queue.size,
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

    private fun fetchPublicIp() {
        Thread {
            try {
                val conn = java.net.URL("https://api.ipify.org").openConnection() as java.net.HttpURLConnection
                conn.connectTimeout = 4000
                conn.readTimeout = 4000
                if (conn.responseCode == 200) {
                    publicIp = conn.inputStream.bufferedReader().readText().trim()
                }
            } catch (_: Exception) { }
        }.apply { isDaemon = true; start() }
    }

    private fun log(message: String) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        val safe = message.replace("\r", " ").replace("\n", " ")
        synchronized(events) {
            events.add(0, "$time  $safe")
            while (events.size > 30) events.removeAt(events.lastIndex)
        }
    }

    private fun allowed(fileName: String): Boolean = MimeTypes.isAllowedByFilter(fileName, filters)

    private fun isLocalOrPrivateAddress(addr: InetAddress): Boolean {
        if (addr.isLoopbackAddress || addr.isSiteLocalAddress || addr.isLinkLocalAddress || addr.isAnyLocalAddress) return true
        val host = addr.hostAddress ?: return false
        return host == "127.0.0.1" || host == "::1" || host.startsWith("192.168.") || host.startsWith("10.") ||
            (host.startsWith("172.") && try { host.split(".")[1].toInt() in 16..31 } catch (_: Exception) { false })
    }

    private fun resolveVirtualPath(cwd: String, arg: String): Pair<String, File>? {
        val combined = if (arg.startsWith("/")) arg else if (cwd == "/") "/$arg" else "$cwd/$arg"
        val parts = mutableListOf<String>()
        for (segment in combined.replace('\\', '/').split('/')) {
            when {
                segment.isEmpty() || segment == "." -> Unit
                segment == ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex)
                segment.contains('\u0000') -> return null
                else -> parts.add(segment)
            }
        }
        val virtualPath = "/" + parts.joinToString("/")
        val base = root.canonicalFile
        val target = if (parts.isEmpty()) base else File(base, parts.joinToString(File.separator)).canonicalFile
        if (target != base && !target.path.startsWith(base.path + File.separator)) return null
        return Pair(virtualPath, target)
    }

    private fun handleSession(control: Socket) {
        activeClients.incrementAndGet()
        var pasvServer: ServerSocket? = null
        var activeTarget: InetSocketAddress? = null

        fun closePasv() {
            try { pasvServer?.close() } catch (_: Exception) { }
            pasvServer = null
        }

        fun openDataSocket(): Socket? {
            val ps = pasvServer
            if (ps != null) {
                return try {
                    ps.soTimeout = 20_000
                    ps.accept()
                } finally {
                    closePasv()
                }
            }
            val target = activeTarget
            if (target != null) {
                activeTarget = null
                return Socket().apply { connect(target, 10_000) }
            }
            return null
        }

        control.use {
            try {
                control.soTimeout = 120_000
                val clientIp = control.inetAddress.hostAddress ?: "desconhecido"
                val input = BufferedInputStream(control.getInputStream())
                val output = BufferedOutputStream(control.getOutputStream())

                fun reply(code: Int, text: String) {
                    output.write("$code $text\r\n".toByteArray(Charsets.UTF_8))
                    output.flush()
                }

                if (networkScope == "local" && !isLocalOrPrivateAddress(control.inetAddress)) {
                    log("[$name] Acesso externo FTP bloqueado · $clientIp")
                    reply(421, "Acesso restrito a rede local (LAN).")
                    return
                }

                val now = System.currentTimeMillis()
                val existingBlock = failedLogins[clientIp]
                if (existingBlock != null && existingBlock.blockedUntil > now) {
                    reply(421, "IP temporariamente bloqueado por tentativas invalidas.")
                    return
                }

                reply(220, "AndServer FTP ($name) pronto.")

                var authenticated = false
                var pendingUser = ""
                var cwd = "/"
                var restOffset = 0L
                var renameFrom: File? = null

                while (running.get() && !control.isClosed) {
                    val line = input.readLineUtf8(4096) ?: break
                    if (line.isBlank()) continue
                    val spaceIdx = line.indexOf(' ')
                    val cmd = (if (spaceIdx > 0) line.substring(0, spaceIdx) else line).uppercase(Locale.US)
                    val arg = if (spaceIdx > 0) line.substring(spaceIdx + 1).trim() else ""

                    requests.incrementAndGet()

                    if (cmd == "QUIT") {
                        reply(221, "Ate logo.")
                        break
                    }
                    if (cmd == "NOOP") {
                        reply(200, "OK")
                        continue
                    }
                    if (cmd == "FEAT") {
                        val feat = "211-Recursos suportados:\r\n UTF8\r\n PASV\r\n EPSV\r\n SIZE\r\n MDTM\r\n REST STREAM\r\n MLST type*;size*;modify*;\r\n211 Fim\r\n"
                        output.write(feat.toByteArray(Charsets.UTF_8))
                        output.flush()
                        continue
                    }
                    if (cmd == "OPTS") {
                        reply(200, "UTF8 ativado.")
                        continue
                    }
                    if (cmd == "SYST") {
                        reply(215, "UNIX Type: L8")
                        continue
                    }
                    if (cmd == "AUTH" || cmd == "PBSZ" || cmd == "PROT") {
                        reply(502, "Use FTP padrao nesta porta ou um perfil HTTPS do AndServer.")
                        continue
                    }
                    if (cmd == "USER") {
                        pendingUser = arg.ifBlank { "anonymous" }
                        if (password.isEmpty()) {
                            authenticated = true
                            log("[$name] Login FTP livre ($pendingUser) · $clientIp")
                            reply(230, "Login autorizado.")
                        } else {
                            authenticated = false
                            reply(331, "Informe a senha para $pendingUser.")
                        }
                        continue
                    }
                    if (cmd == "PASS") {
                        if (password.isEmpty()) {
                            authenticated = true
                            reply(230, "Login autorizado.")
                        } else if (MessageDigest.isEqual(password.toByteArray(Charsets.UTF_8), arg.toByteArray(Charsets.UTF_8))) {
                            authenticated = true
                            failedLogins.remove(clientIp)
                            log("[$name] Login FTP autenticado ($pendingUser) · $clientIp")
                            reply(230, "Login autorizado.")
                        } else {
                            val block = failedLogins.compute(clientIp) { _, prev ->
                                val b = prev ?: IpBlock()
                                b.count++
                                if (b.count >= 5) {
                                    b.blockedUntil = System.currentTimeMillis() + 5 * 60 * 1000L
                                    log("[$name] 🛡️ IP bloqueado no FTP (5 falhas): $clientIp")
                                }
                                b
                            }
                            if (block != null && block.blockedUntil > System.currentTimeMillis()) {
                                reply(421, "Muitas falhas. IP bloqueado por 5 minutos.")
                                break
                            }
                            reply(530, "Credenciais invalidas.")
                        }
                        continue
                    }

                    if (!authenticated) {
                        reply(530, "Faca login com USER e PASS primeiro.")
                        continue
                    }

                    when (cmd) {
                        "PWD", "XPWD" -> reply(257, "\"$cwd\" e o diretorio atual.")
                        "TYPE" -> reply(200, "Tipo definido para $arg.")
                        "MODE", "STRU" -> reply(200, "OK.")
                        "CDUP", "XCUP" -> {
                            val resolved = resolveVirtualPath(cwd, "..")
                            if (resolved != null && resolved.second.isDirectory) {
                                cwd = resolved.first
                                reply(250, "Diretorio alterado para $cwd")
                            } else reply(550, "Nao foi possivel subir diretorio.")
                        }
                        "CWD", "XCWD" -> {
                            val resolved = resolveVirtualPath(cwd, arg.ifEmpty { "/" })
                            if (resolved != null && resolved.second.isDirectory) {
                                cwd = resolved.first
                                reply(250, "Diretorio alterado para $cwd")
                            } else reply(550, "Diretorio nao encontrado.")
                        }
                        "PASV" -> {
                            closePasv()
                            val ds = ServerSocket(0)
                            pasvServer = ds
                            val localAddr = (control.localAddress as? Inet4Address)?.hostAddress
                                ?.takeIf { it != "0.0.0.0" } ?: FormatUtils.getLanAddress()
                            val ipParts = localAddr.split('.').let { if (it.size == 4) it else listOf("127", "0", "0", "1") }
                            val p = ds.localPort
                            val p1 = p / 256
                            val p2 = p % 256
                            reply(227, "Entering Passive Mode (${ipParts[0]},${ipParts[1]},${ipParts[2]},${ipParts[3]},$p1,$p2).")
                        }
                        "EPSV" -> {
                            closePasv()
                            val ds = ServerSocket(0)
                            pasvServer = ds
                            reply(229, "Entering Extended Passive Mode (|||${ds.localPort}|).")
                        }
                        "PORT" -> {
                            closePasv()
                            val nums = arg.split(',').mapNotNull { it.trim().toIntOrNull() }
                            if (nums.size != 6) {
                                reply(501, "Parametro PORT invalido.")
                            } else {
                                val host = "${nums[0]}.${nums[1]}.${nums[2]}.${nums[3]}"
                                val targetPort = nums[4] * 256 + nums[5]
                                if (host != clientIp || targetPort !in 1024..65535) {
                                    reply(501, "Endereco PORT rejeitado por seguranca.")
                                } else {
                                    activeTarget = InetSocketAddress(host, targetPort)
                                    reply(200, "PORT aceito.")
                                }
                            }
                        }
                        "REST" -> {
                            restOffset = arg.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
                            reply(350, "Reiniciando em $restOffset.")
                        }
                        "SIZE" -> {
                            val target = resolveVirtualPath(cwd, arg)?.second
                            if (target != null && target.isFile && allowed(target.name)) {
                                reply(213, target.length().toString())
                            } else reply(550, "Arquivo nao disponivel.")
                        }
                        "MDTM" -> {
                            val target = resolveVirtualPath(cwd, arg)?.second
                            if (target != null && target.exists()) {
                                val fmt = SimpleDateFormat("yyyyMMddHHmmss", Locale.US).apply {
                                    timeZone = TimeZone.getTimeZone("UTC")
                                }
                                reply(213, fmt.format(Date(target.lastModified())))
                            } else reply(550, "Arquivo nao encontrado.")
                        }
                        "LIST", "NLST", "MLSD" -> {
                            val cleanArg = if (arg.startsWith("-")) "" else arg
                            val target = resolveVirtualPath(cwd, cleanArg)?.second
                            if (target == null || !target.exists()) {
                                reply(550, "Caminho nao encontrado.")
                            } else {
                                reply(150, "Abrindo conexao de dados para listagem.")
                                val dataSock = try { openDataSocket() } catch (_: Exception) { null }
                                if (dataSock == null) {
                                    reply(425, "Nao foi possivel abrir conexao de dados.")
                                } else {
                                    dataSock.use { ds ->
                                        val items = (if (target.isDirectory) target.listFiles()?.toList().orEmpty() else listOf(target))
                                            .filter { it.isDirectory || allowed(it.name) }
                                            .sortedWith(compareByDescending<File> { it.isDirectory }.thenBy { it.name.lowercase() })

                                        val sb = StringBuilder()
                                        val mlsdFmt = SimpleDateFormat("yyyyMMddHHmmss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
                                        val lsFmt = SimpleDateFormat("MMM dd HH:mm", Locale.US)

                                        for (f in items) {
                                            when (cmd) {
                                                "NLST" -> sb.append(f.name).append("\r\n")
                                                "MLSD" -> {
                                                    val t = if (f.isDirectory) "dir" else "file"
                                                    val sz = if (f.isFile) "size=${f.length()};" else ""
                                                    sb.append("type=$t;${sz}modify=${mlsdFmt.format(Date(f.lastModified()))}; ${f.name}\r\n")
                                                }
                                                else -> {
                                                    val perms = if (f.isDirectory) "drwxr-xr-x" else "-rw-r--r--"
                                                    val sz = if (f.isFile) f.length() else 4096L
                                                    val dt = lsFmt.format(Date(f.lastModified()))
                                                    sb.append("$perms 1 andserver andserver ${sz.toString().padStart(10)} $dt ${f.name}\r\n")
                                                }
                                            }
                                        }
                                        val payload = sb.toString().toByteArray(Charsets.UTF_8)
                                        ds.getOutputStream().write(payload)
                                        ds.getOutputStream().flush()
                                        bytesSent.addAndGet(payload.size.toLong())
                                    }
                                    reply(226, "Listagem concluida.")
                                }
                            }
                        }
                        "RETR" -> {
                            val target = resolveVirtualPath(cwd, arg)?.second
                            if (target == null || !target.isFile || !allowed(target.name)) {
                                restOffset = 0L
                                reply(550, "Arquivo nao encontrado.")
                            } else {
                                val startPos = restOffset.coerceAtMost(target.length())
                                restOffset = 0L
                                reply(150, "Iniciando download de ${target.name} (${target.length() - startPos} bytes).")
                                val dataSock = try { openDataSocket() } catch (_: Exception) { null }
                                if (dataSock == null) {
                                    reply(425, "Falha ao abrir canal de dados.")
                                } else {
                                    powerManager?.onTransferStart()
                                    try {
                                        dataSock.use { ds ->
                                            val out = BufferedOutputStream(ds.getOutputStream(), 64 * 1024)
                                            RandomAccessFile(target, "r").use { raf ->
                                                raf.seek(startPos)
                                                BufferPool.use { buf ->
                                                    while (running.get()) {
                                                        val r = raf.read(buf)
                                                        if (r < 0) break
                                                        out.write(buf, 0, r)
                                                        bytesSent.addAndGet(r.toLong())
                                                        speedLimiter.throttle(r)
                                                    }
                                                }
                                            }
                                            out.flush()
                                        }
                                        log("[$name] Download FTP · ${target.name} · $clientIp")
                                        reply(226, "Transferencia concluida.")
                                    } finally {
                                        powerManager?.onTransferEnd()
                                    }
                                }
                            }
                        }
                        "STOR", "APPE" -> {
                            val resolved = resolveVirtualPath(cwd, arg)
                            val target = resolved?.second
                            val appendMode = cmd == "APPE"
                            restOffset = 0L
                            if (target == null || target == root || !allowed(target.name)) {
                                reply(553, "Nome de arquivo nao permitido.")
                            } else {
                                target.parentFile?.mkdirs()
                                reply(150, "Pronto para receber ${target.name}.")
                                val dataSock = try { openDataSocket() } catch (_: Exception) { null }
                                if (dataSock == null) {
                                    reply(425, "Falha ao abrir canal de dados.")
                                } else {
                                    val existed = target.exists()
                                    val temp = if (appendMode && existed) target else File(target.parentFile, ".${target.name}.${UUID.randomUUID()}.upload")
                                    var totalRead = 0L
                                    powerManager?.onTransferStart()
                                    try {
                                        dataSock.use { ds ->
                                            val dataIn = ds.getInputStream()
                                            java.io.FileOutputStream(temp, appendMode && existed).use { fos ->
                                                BufferPool.use { buf ->
                                                    while (running.get()) {
                                                        val r = dataIn.read(buf)
                                                        if (r < 0) break
                                                        fos.write(buf, 0, r)
                                                        totalRead += r
                                                        bytesReceived.addAndGet(r.toLong())
                                                        speedLimiter.throttle(r)
                                                    }
                                                }
                                                fos.fd.sync()
                                            }
                                        }
                                        if (temp != target) {
                                            try {
                                                Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                                            } catch (_: Exception) {
                                                Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
                                            }
                                        }
                                        if (!existed) fileCount.incrementAndGet()
                                        log("[$name] Upload FTP · ${target.name} ($totalRead B) · $clientIp")
                                        reply(226, "Upload concluido ($totalRead bytes).")
                                    } finally {
                                        powerManager?.onTransferEnd()
                                        if (temp != target && temp.exists()) temp.delete()
                                    }
                                }
                            }
                        }
                        "DELE" -> {
                            val target = resolveVirtualPath(cwd, arg)?.second
                            if (target != null && target.isFile && target != root && target.delete()) {
                                fileCount.decrementAndGet()
                                log("[$name] Removido via FTP · ${target.name}")
                                reply(250, "Arquivo removido.")
                            } else reply(550, "Nao foi possivel remover arquivo.")
                        }
                        "MKD", "XMKD" -> {
                            val resolved = resolveVirtualPath(cwd, arg)
                            if (resolved != null && !resolved.second.exists() && resolved.second.mkdirs()) {
                                log("[$name] Pasta criada via FTP · ${resolved.first}")
                                reply(257, "\"${resolved.first}\" criado.")
                            } else reply(550, "Nao foi possivel criar diretorio.")
                        }
                        "RMD", "XRMD" -> {
                            val target = resolveVirtualPath(cwd, arg)?.second
                            if (target != null && target.isDirectory && target != root && target.deleteRecursively()) {
                                refreshFileCountAsync()
                                log("[$name] Pasta removida via FTP · ${target.name}")
                                reply(250, "Diretorio removido.")
                            } else reply(550, "Nao foi possivel remover diretorio.")
                        }
                        "RNFR" -> {
                            val target = resolveVirtualPath(cwd, arg)?.second
                            if (target != null && target.exists() && target != root) {
                                renameFrom = target
                                reply(350, "Pronto para RNTO.")
                            } else reply(550, "Origem nao encontrada.")
                        }
                        "RNTO" -> {
                            val src = renameFrom
                            renameFrom = null
                            val dest = resolveVirtualPath(cwd, arg)?.second
                            if (src != null && dest != null && dest != root && src.renameTo(dest)) {
                                log("[$name] Renomeado via FTP · ${src.name} -> ${dest.name}")
                                reply(250, "Renomeado com sucesso.")
                            } else reply(550, "Falha ao renomear.")
                        }
                        "ABOR" -> {
                            closePasv()
                            reply(226, "Operacao abortada.")
                        }
                        else -> reply(502, "Comando nao implementado.")
                    }
                }
            } catch (_: Exception) {
            } finally {
                closePasv()
                activeClients.decrementAndGet()
                openSockets.remove(control)
            }
        }
    }

    private fun BufferedInputStream.readLineUtf8(maxBytes: Int): String? {
        val bos = java.io.ByteArrayOutputStream(64)
        var count = 0
        while (count < maxBytes) {
            val b = read()
            if (b < 0) return if (bos.size() == 0) null else bos.toString("UTF-8")
            count++
            if (b == '\n'.code) break
            if (b != '\r'.code) bos.write(b)
        }
        return bos.toString("UTF-8")
    }
}
