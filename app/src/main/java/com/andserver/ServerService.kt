package com.andserver

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Serviço de primeiro plano (Foreground Service) multi-instância do AndServer.
 * Orquestra múltiplos servidores simultâneos em portas e protocolos distintos (HTTPS, HTTP, WebDAV, FTP, Proxy, etc.),
 * mantendo descoberta mDNS/NSD individual, notificação consolidada em tempo real e eficiência energética.
 */
class ServerService : Service() {
    private val binder = LocalBinder()
    private val activeServers = ConcurrentHashMap<String, ManagedServer>()
    private val generations = ConcurrentHashMap<String, Int>()
    private val nsdListeners = ConcurrentHashMap<String, NsdManager.RegistrationListener>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var nsdManager: NsdManager? = null
    val powerManager by lazy { DevicePowerManager(this) }

    fun getStorageRoot(location: String, subFolder: String = ""): File {
        val base = if (location == "external") {
            getExternalFilesDir(null) ?: filesDir
        } else {
            filesDir
        }
        val hosted = File(base, "hosted").apply { mkdirs() }
        val cleanSub = ServerRepository.sanitizeSubFolder(subFolder)
        return if (cleanSub.isEmpty()) hosted else File(hosted, cleanSub).apply { mkdirs() }
    }

    fun isAnyRunning(): Boolean = activeServers.values.any { it.isRunning() }

    fun isRunning(serverId: String): Boolean = activeServers[serverId]?.isRunning() == true

    fun snapshot(serverId: String? = null): ServerSnapshot {
        val targetId = serverId ?: ServerRepository.getSelectedId(this)
        activeServers[targetId]?.takeIf { it.isRunning() }?.let { return it.snapshot() }

        val cfg = ServerRepository.getById(this, targetId) ?: ServerRepository.loadAll(this).first()
        return buildOfflineSnapshot(cfg)
    }

    fun clusterSnapshot(): ClusterSnapshot {
        val configs = ServerRepository.loadAll(this)
        val prefs = getSharedPreferences("andserver", MODE_PRIVATE)
        val primaryLoc = prefs.getString("storage_location", "internal") ?: "internal"
        val primaryRoot = getStorageRoot(primaryLoc)
        val (ramTotal, _, ramUsed) = powerManager.getRamStats()
        val (storageTotal, storageFree) = powerManager.getStorageStats(primaryRoot)
        val batteryTemp = powerManager.batteryTempCelsius
        val powerLabel = powerManager.getPowerProfileLabel()

        val snapshots = configs.map { cfg ->
            val runningInstance = activeServers[cfg.id]?.takeIf { it.isRunning() }
            runningInstance?.snapshot() ?: buildOfflineSnapshot(
                cfg,
                ramUsed = ramUsed,
                ramTotal = ramTotal,
                storageFree = storageFree,
                storageTotal = storageTotal,
                batteryTemp = batteryTemp,
                powerLabel = powerLabel
            )
        }

        return ClusterSnapshot(
            instances = snapshots,
            activeCount = snapshots.count { it.running },
            totalCount = snapshots.size,
            totalRequests = snapshots.sumOf { it.requests },
            totalClients = snapshots.sumOf { it.clients },
            totalBytesReceived = snapshots.sumOf { it.bytesReceived },
            totalBytesSent = snapshots.sumOf { it.bytesSent },
            totalBlockedIps = snapshots.sumOf { it.blockedIpsCount },
            powerProfile = powerLabel,
            ramUsedBytes = ramUsed,
            ramTotalBytes = ramTotal,
            storageFreeBytes = storageFree,
            storageTotalBytes = storageTotal,
            batteryTemp = batteryTemp
        )
    }

    private fun buildOfflineSnapshot(
        cfg: ServerConfig,
        ramUsed: Long? = null,
        ramTotal: Long? = null,
        storageFree: Long? = null,
        storageTotal: Long? = null,
        batteryTemp: Float? = null,
        powerLabel: String? = null
    ): ServerSnapshot {
        val root = getStorageRoot(cfg.storageLocation, cfg.subFolder)
        val (rTotal, _, rUsed) = if (ramTotal != null && ramUsed != null) Triple(ramTotal, 0L, ramUsed) else powerManager.getRamStats()
        val (sTotal, sFree) = if (storageTotal != null && storageFree != null) Pair(storageTotal, storageFree) else powerManager.getStorageStats(root)
        val scheme = when {
            cfg.type == "ftp" -> "ftp"
            cfg.useTls -> "https"
            else -> "http"
        }
        return ServerSnapshot(
            running = false,
            port = cfg.port,
            requests = 0L,
            clients = 0,
            files = root.listFiles()?.count { it.isFile } ?: 0,
            startedAt = 0L,
            recentEvents = emptyList(),
            type = cfg.type,
            bytesReceived = 0L,
            bytesSent = 0L,
            networkScope = cfg.networkScope,
            publicIp = null,
            storageLocation = cfg.storageLocation,
            powerProfile = powerLabel ?: powerManager.getPowerProfileLabel(),
            ramUsedBytes = rUsed,
            ramTotalBytes = rTotal,
            storageFreeBytes = sFree,
            storageTotalBytes = sTotal,
            batteryTemp = batteryTemp ?: powerManager.batteryTempCelsius,
            blockedIpsCount = 0,
            id = cfg.id,
            name = cfg.name,
            scheme = scheme,
            subFolder = cfg.subFolder
        )
    }

    fun clearBlockedIps(serverId: String? = null) {
        if (serverId != null) {
            activeServers[serverId]?.clearBlockedIps()
        } else {
            activeServers.values.forEach { it.clearBlockedIps() }
        }
    }

    inner class LocalBinder : Binder() {
        fun service() = this@ServerService
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP, ACTION_STOP_ALL -> {
                stopAllServers()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            ACTION_STOP_INSTANCE -> {
                val id = intent.getStringExtra(EXTRA_SERVER_ID)
                if (!id.isNullOrBlank()) {
                    stopServerInstance(id)
                }
                refreshForegroundOrStop()
            }
            ACTION_START_INSTANCE -> {
                val id = intent.getStringExtra(EXTRA_SERVER_ID) ?: ServerRepository.getSelectedId(this)
                val cfg = ServerRepository.getById(this, id) ?: ServerRepository.loadAll(this).first()
                ensureForeground()
                launchServerInstance(applyGlobalSpeedFallback(cfg))
                refreshNotification()
            }
            ACTION_START_ALL -> {
                val bootOnly = intent.getBooleanExtra(EXTRA_AUTOSTART_ONLY, false)
                val all = ServerRepository.loadAll(this)
                val toStart = if (bootOnly) all.filter { it.autoStart } else all
                if (toStart.isNotEmpty()) {
                    ensureForeground()
                    toStart.forEach { cfg -> launchServerInstance(applyGlobalSpeedFallback(cfg)) }
                    refreshNotification()
                }
            }
            ACTION_START -> {
                val targetId = intent.getStringExtra(EXTRA_SERVER_ID)
                if (!targetId.isNullOrBlank()) {
                    val cfg = ServerRepository.getById(this, targetId) ?: ServerRepository.loadAll(this).first()
                    ensureForeground()
                    launchServerInstance(applyGlobalSpeedFallback(cfg))
                    refreshNotification()
                } else {
                    val selectedId = ServerRepository.getSelectedId(this)
                    val cfg = ServerRepository.getById(this, selectedId) ?: ServerRepository.loadAll(this).first()
                    ensureForeground()
                    launchServerInstance(applyGlobalSpeedFallback(cfg))
                    refreshNotification()
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun applyGlobalSpeedFallback(cfg: ServerConfig): ServerConfig {
        val globalSpeed = getSharedPreferences("andserver", MODE_PRIVATE).getLong("speed_limit", 0L)
        return if (cfg.speedLimitBytesPerSec > 0L) cfg else cfg.copy(speedLimitBytesPerSec = globalSpeed)
    }

    override fun onDestroy() {
        stopAllServers()
        powerManager.releaseAll()
        super.onDestroy()
    }

    private fun stopServerInstance(serverId: String) {
        generations.compute(serverId) { _, v -> (v ?: 0) + 1 }
        activeServers.remove(serverId)?.stop()
        unregisterDiscovery(serverId)
    }

    private fun stopAllServers() {
        activeServers.keys.toList().forEach { id ->
            stopServerInstance(id)
        }
        activeServers.clear()
        powerManager.releaseAll()
    }

    private fun launchServerInstance(config: ServerConfig) {
        // Interrompe a própria instância anterior ou outra instância ativa que esteja usando a mesma porta
        stopServerInstance(config.id)
        activeServers.entries.firstOrNull { it.value.port == config.port }?.key?.let { conflictingId ->
            stopServerInstance(conflictingId)
        }

        val ownGen = generations.compute(config.id) { _, v -> (v ?: 0) + 1 } ?: 1
        val version = try {
            packageManager.getPackageInfo(packageName, 0).versionName ?: "2.0"
        } catch (_: Exception) { "2.0" }

        val root = getStorageRoot(config.storageLocation, config.subFolder)
        if (config.type == "site" || config.subFolder.isEmpty()) {
            SiteTemplateManager.ensureSiteTemplate(root)
        }

        val onInstanceExit: () -> Unit = {
            mainHandler.post {
                if (generations[config.id] == ownGen) {
                    activeServers.remove(config.id)
                    unregisterDiscovery(config.id)
                    refreshForegroundOrStop()
                }
            }
        }

        val instance: ManagedServer = if (config.type == "ftp") {
            LanFtpServer(
                id = config.id,
                name = config.name,
                port = config.port,
                root = root,
                filters = config.filters,
                workers = config.workers,
                password = config.password,
                networkScope = config.networkScope,
                storageLocation = config.storageLocation,
                subFolder = config.subFolder,
                powerManager = powerManager,
                speedLimitBytesPerSec = config.speedLimitBytesPerSec,
                onExit = onInstanceExit
            )
        } else {
            LanHttpServer(
                port = config.port,
                root = root,
                type = config.type,
                filters = config.filters,
                workers = config.workers,
                password = config.password,
                networkScope = config.networkScope,
                tlsContext = TlsIdentity.sslContext(),
                certificatePem = TlsIdentity.certificatePem(),
                appVersion = version,
                storageLocation = config.storageLocation,
                powerManager = powerManager,
                speedLimitBytesPerSec = config.speedLimitBytesPerSec,
                id = config.id,
                name = config.name,
                subFolder = config.subFolder,
                autoStart = config.autoStart,
                useTls = config.useTls,
                onConfigure = { updated ->
                    mainHandler.postDelayed({
                        if (generations[config.id] == ownGen) {
                            ServerRepository.upsert(this@ServerService, updated)
                            launchServerInstance(updated)
                            refreshNotification()
                        }
                    }, 300)
                },
                onExit = onInstanceExit
            )
        }

        activeServers[config.id] = instance
        instance.start()
        advertise(instance)
    }

    private fun advertise(server: ManagedServer) {
        unregisterDiscovery(server.id)
        try {
            val manager = (getSystemService(Context.NSD_SERVICE) as? NsdManager) ?: return
            val listener = object : NsdManager.RegistrationListener {
                override fun onServiceRegistered(info: NsdServiceInfo) {}
                override fun onRegistrationFailed(info: NsdServiceInfo, errorCode: Int) { nsdListeners.remove(server.id) }
                override fun onServiceUnregistered(info: NsdServiceInfo) {}
                override fun onUnregistrationFailed(info: NsdServiceInfo, errorCode: Int) {}
            }
            val serviceType = when (server.protocolScheme) {
                "ftp" -> "_ftp._tcp."
                "http" -> "_http._tcp."
                else -> "_https._tcp."
            }
            val safeName = server.name.replace(Regex("[^a-zA-Z0-9 -]"), "").take(24).ifBlank { "Node" }
            val info = NsdServiceInfo().apply {
                serviceName = "AndServer-$safeName-${server.port}"
                this.serviceType = serviceType
                setPort(server.port)
            }
            nsdManager = manager
            nsdListeners[server.id] = listener
            manager.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (_: Exception) {
            nsdListeners.remove(server.id)
        }
    }

    private fun unregisterDiscovery(serverId: String) {
        val listener = nsdListeners.remove(serverId) ?: return
        try { nsdManager?.unregisterService(listener) } catch (_: Exception) { }
    }

    private fun ensureForeground() {
        startForeground(NOTIFICATION_ID, buildNotification())
    }

    private fun refreshNotification() {
        if (!isAnyRunning()) return
        val nm = getSystemService(NotificationManager::class.java)
        nm?.notify(NOTIFICATION_ID, buildNotification())
    }

    private fun refreshForegroundOrStop() {
        if (isAnyRunning()) {
            refreshNotification()
        } else {
            powerManager.releaseAll()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun buildNotification(): Notification {
        val channelId = "andserver"
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(channelId, "Servidores AndServer", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, channelId) else Notification.Builder(this)
        val flags = if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE else PendingIntent.FLAG_UPDATE_CURRENT
        val open = PendingIntent.getActivity(this, 1, Intent(this, MainActivity::class.java), flags)
        val stopAll = PendingIntent.getService(this, 2, Intent(this, ServerService::class.java).setAction(ACTION_STOP_ALL), flags)

        val runningList = activeServers.values.filter { it.isRunning() }.sortedBy { it.port }
        val powerLabel = if (powerManager.isCharging) "⚡ Energia" else "🔋 ${powerManager.batteryPercent}%"

        val title = when (runningList.size) {
            0 -> "AndServer · Inicializando..."
            1 -> "AndServer Ativo · ${runningList.first().name}"
            else -> "AndServer · ${runningList.size} Servidores Ativos"
        }
        val summary = if (runningList.isEmpty()) {
            "Preparando instâncias de rede · $powerLabel"
        } else {
            runningList.joinToString("  |  ") { "${it.protocolScheme.uppercase()} :${it.port}" } + " · $powerLabel"
        }

        return builder.setContentTitle(title)
            .setContentText(summary)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(android.R.drawable.ic_media_pause, if (runningList.size > 1) "Parar Todos" else "Parar", stopAll)
            .build()
    }

    companion object {
        const val ACTION_START = "com.andserver.START"
        const val ACTION_START_INSTANCE = "com.andserver.START_INSTANCE"
        const val ACTION_START_ALL = "com.andserver.START_ALL"
        const val ACTION_STOP = "com.andserver.STOP"
        const val ACTION_STOP_INSTANCE = "com.andserver.STOP_INSTANCE"
        const val ACTION_STOP_ALL = "com.andserver.STOP_ALL"

        const val EXTRA_SERVER_ID = "server_id"
        const val EXTRA_AUTOSTART_ONLY = "autostart_only"

        const val DEFAULT_TLS_PORT = 8443
        const val NOTIFICATION_ID = 41
    }
}
