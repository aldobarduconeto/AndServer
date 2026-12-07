package com.andserver

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ServiceConnection
import android.content.pm.PackageInstaller
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import java.io.File

/**
 * Atividade principal e Shell Multi-Servidor do AndServer.
 * Coordena janelas edge-to-edge, navegação responsiva entre abas (Visão geral, Servidores, Atualizar, Ajustes),
 * comunicação com ServerService multi-instância e orquestração simultânea de servidores.
 */
class MainActivity : Activity() {

    private val prefs by lazy { getSharedPreferences("andserver", MODE_PRIVATE) }
    private val handler = Handler(Looper.getMainLooper())
    private val localPower by lazy { DevicePowerManager(this) }

    private lateinit var body: LinearLayout
    private lateinit var navButtons: List<Button>
    private var screen = 0
    private var service: ServerService? = null
    private var bound = false

    private var selectedServerId: String = "srv_default"
    private var editingDraft: ServerConfig? = null

    private lateinit var dashboardView: DashboardView
    private lateinit var setupView: SetupView
    private lateinit var settingsView: SettingsView
    private lateinit var updatesView: UpdatesView

    private var releaseReceiverRegistered = false
    private val installReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    @Suppress("DEPRECATION")
                    val confirmation = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                    if (confirmation != null) startActivity(confirmation.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
                PackageInstaller.STATUS_SUCCESS -> Toast.makeText(this@MainActivity, "Atualização instalada.", Toast.LENGTH_LONG).show()
                else -> Toast.makeText(this@MainActivity, "Instalação não concluída: ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "verifique a assinatura do APK"}", Toast.LENGTH_LONG).show()
            }
        }
    }

    val isTablet: Boolean
        get() = resources.configuration.smallestScreenWidthDp >= 600 || resources.configuration.screenWidthDp >= 640

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            service = (binder as? ServerService.LocalBinder)?.service()
            bound = true
            renderScreen()
        }
        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
            bound = false
            renderScreen()
        }
    }

    private val ticker = object : Runnable {
        override fun run() {
            if (screen == 0) {
                dashboardView.update(currentClusterSnapshot(), selectedServerId, isTablet)
            }
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Garante inicialização/migração do repositório multi-servidor
        ServerRepository.loadAll(this)
        selectedServerId = ServerRepository.getSelectedId(this)

        dashboardView = DashboardView(this)
        setupView = SetupView(
            activity = this,
            onSaved = { savedCfg, shouldStart ->
                editingDraft = null
                selectedServerId = savedCfg.id
                ServerRepository.setSelectedId(this, savedCfg.id)
                if (shouldStart || service?.isRunning(savedCfg.id) == true) {
                    startServerInstance(savedCfg.id, showDashboard = true)
                } else {
                    screen = 0
                    renderScreen()
                }
            },
            onDeleted = { deletedId ->
                stopServerInstance(deletedId)
                if (ServerRepository.delete(this, deletedId)) {
                    editingDraft = null
                    selectedServerId = ServerRepository.getSelectedId(this)
                    Toast.makeText(this, "Servidor removido.", Toast.LENGTH_SHORT).show()
                    renderScreen()
                }
            }
        )
        settingsView = SettingsView(
            activity = this,
            onRestartActiveServers = { restartAllRunningServers() },
            onRefreshScreen = { renderScreen() },
            onQuickProvisionType = { typeId -> quickProvisionServer(typeId) }
        )
        updatesView = UpdatesView(this) { filter -> registerInstallReceiver(filter) }

        applyKeepScreenOn()
        val loc = prefs.getString("storage_location", "internal") ?: "internal"
        val activeBase = if (loc == "external") (getExternalFilesDir(null) ?: filesDir) else filesDir
        SiteTemplateManager.ensureSiteTemplate(File(activeBase, "hosted"))
        buildShell()
        renderScreen()
    }

    override fun onStart() {
        super.onStart()
        bindService(Intent(this, ServerService::class.java), connection, Context.BIND_AUTO_CREATE)
        handler.post(ticker)
    }

    override fun onStop() {
        super.onStop()
        handler.removeCallbacks(ticker)
        if (bound) {
            unbindService(connection)
            bound = false
        }
    }

    override fun onDestroy() {
        if (releaseReceiverRegistered) {
            try { unregisterReceiver(installReceiver) } catch (_: Exception) { }
            releaseReceiverRegistered = false
        }
        super.onDestroy()
    }

    private fun currentClusterSnapshot(): ClusterSnapshot {
        service?.clusterSnapshot()?.let { return it }

        val configs = ServerRepository.loadAll(this)
        val (ramTotal, _, ramUsed) = localPower.getRamStats()
        val loc = prefs.getString("storage_location", "internal") ?: "internal"
        val baseDir = if (loc == "external") (getExternalFilesDir(null) ?: filesDir) else filesDir
        val rootDir = File(baseDir, "hosted").apply { mkdirs() }
        val (storageTotal, storageFree) = localPower.getStorageStats(rootDir)
        val powerLabel = localPower.getPowerProfileLabel()
        val temp = localPower.batteryTempCelsius

        val instances = configs.map { cfg ->
            val scheme = when {
                cfg.type == "ftp" -> "ftp"
                cfg.useTls -> "https"
                else -> "http"
            }
            ServerSnapshot(
                running = false,
                port = cfg.port,
                requests = 0L,
                clients = 0,
                files = 0,
                startedAt = 0L,
                recentEvents = emptyList(),
                type = cfg.type,
                bytesReceived = 0L,
                bytesSent = 0L,
                networkScope = cfg.networkScope,
                publicIp = null,
                storageLocation = cfg.storageLocation,
                powerProfile = powerLabel,
                ramUsedBytes = ramUsed,
                ramTotalBytes = ramTotal,
                storageFreeBytes = storageFree,
                storageTotalBytes = storageTotal,
                batteryTemp = temp,
                blockedIpsCount = 0,
                id = cfg.id,
                name = cfg.name,
                scheme = scheme,
                subFolder = cfg.subFolder
            )
        }

        return ClusterSnapshot(
            instances = instances,
            activeCount = 0,
            totalCount = instances.size,
            totalRequests = 0L,
            totalClients = 0,
            totalBytesReceived = 0L,
            totalBytesSent = 0L,
            totalBlockedIps = 0,
            powerProfile = powerLabel,
            ramUsedBytes = ramUsed,
            ramTotalBytes = ramTotal,
            storageFreeBytes = storageFree,
            storageTotalBytes = storageTotal,
            batteryTemp = temp
        )
    }

    private fun buildShell() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(UiTheme.bg)
            fitsSystemWindows = false
        }

        val baseHeaderPadH = if (isTablet) UiTheme.dp(this, 32) else UiTheme.dp(this, 20)
        val baseHeaderPadTop = if (isTablet) UiTheme.dp(this, 24) else UiTheme.dp(this, 18)
        val baseBodyPadH = if (isTablet) UiTheme.dp(this, 32) else UiTheme.dp(this, 18)
        val baseBodyPadV = if (isTablet) UiTheme.dp(this, 20) else UiTheme.dp(this, 14)

        val header = LinearLayout(this).apply {
            orientation = if (isTablet) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            gravity = if (isTablet) Gravity.CENTER_VERTICAL else Gravity.START
            setPadding(baseHeaderPadH, baseHeaderPadTop, baseHeaderPadH, UiTheme.dp(this@MainActivity, 14))
        }

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            clipToPadding = false
        }

        val scrollInner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }

        val contentMaxWidth = if (isTablet) UiTheme.dp(this, 1020) else ViewGroup.LayoutParams.MATCH_PARENT
        body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(baseBodyPadH, baseBodyPadV, baseBodyPadH, UiTheme.dp(this@MainActivity, 36))
            clipToPadding = false
        }

        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            root.setOnApplyWindowInsetsListener { _, insets ->
                val safeInsets = insets.getInsets(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
                )
                header.setPadding(
                    baseHeaderPadH + safeInsets.left,
                    baseHeaderPadTop + safeInsets.top,
                    baseHeaderPadH + safeInsets.right,
                    UiTheme.dp(this, 14)
                )
                body.setPadding(
                    baseBodyPadH + safeInsets.left,
                    baseBodyPadV,
                    baseBodyPadH + safeInsets.right,
                    UiTheme.dp(this, 36) + safeInsets.bottom
                )
                insets
            }
        } else if (Build.VERSION.SDK_INT >= 28) {
            @Suppress("DEPRECATION")
            root.setOnApplyWindowInsetsListener { _, insets ->
                val cutout = insets.displayCutout
                val topSafe = maxOf(insets.systemWindowInsetTop, cutout?.safeInsetTop ?: 0)
                val bottomSafe = maxOf(insets.systemWindowInsetBottom, cutout?.safeInsetBottom ?: 0)
                val leftSafe = maxOf(insets.systemWindowInsetLeft, cutout?.safeInsetLeft ?: 0)
                val rightSafe = maxOf(insets.systemWindowInsetRight, cutout?.safeInsetRight ?: 0)
                header.setPadding(
                    baseHeaderPadH + leftSafe,
                    baseHeaderPadTop + topSafe,
                    baseHeaderPadH + rightSafe,
                    UiTheme.dp(this, 14)
                )
                body.setPadding(
                    baseBodyPadH + leftSafe,
                    baseBodyPadV,
                    baseBodyPadH + rightSafe,
                    UiTheme.dp(this, 36) + bottomSafe
                )
                insets
            }
        }

        val titleContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            if (isTablet) layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        val tagLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = UiTheme.roundedDrawable(this@MainActivity, UiTheme.panelAlt, UiTheme.panelBorder, UiTheme.dp(this@MainActivity, 1), UiTheme.dp(this@MainActivity, 16).toFloat())
            setPadding(UiTheme.dp(this@MainActivity, 8), UiTheme.dp(this@MainActivity, 4), UiTheme.dp(this@MainActivity, 12), UiTheme.dp(this@MainActivity, 4))
        }
        val appIcon = ImageView(this).apply {
            setImageResource(R.mipmap.ic_launcher)
        }
        tagLayout.addView(appIcon, LinearLayout.LayoutParams(UiTheme.dp(this, 18), UiTheme.dp(this, 18)).apply { rightMargin = UiTheme.dp(this@MainActivity, 6) })
        tagLayout.addView(UiTheme.label(this, "AND SERVER · MULTI-NODE", 11, UiTheme.mint, bold = true))
        titleContainer.addView(tagLayout, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val appTitle = UiTheme.label(this, "Central de Servidores", if (isTablet) 28 else 24, UiTheme.textPrimary, bold = true).apply {
            setPadding(0, UiTheme.dp(this@MainActivity, 6), 0, UiTheme.dp(this@MainActivity, 2))
        }
        val appSubtitle = UiTheme.label(this, "Múltiplos servidores simultâneos: HTTPS, WebDAV, FTP, Streaming, Proxy, Chat e IoT", 13, UiTheme.textMuted)
        titleContainer.addView(appTitle)
        titleContainer.addView(appSubtitle)
        header.addView(titleContainer)

        val navWrapper = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = UiTheme.roundedDrawable(this@MainActivity, UiTheme.panel, UiTheme.panelBorder, UiTheme.dp(this@MainActivity, 1), UiTheme.dp(this@MainActivity, 14).toFloat())
            setPadding(UiTheme.dp(this@MainActivity, 4), UiTheme.dp(this@MainActivity, 4), UiTheme.dp(this@MainActivity, 4), UiTheme.dp(this@MainActivity, 4))
        }

        val navTitles = listOf("Visão geral", "Servidores", "Atualizar", "Ajustes")
        navButtons = navTitles.mapIndexed { index, title ->
            Button(this).apply {
                text = title
                textSize = if (isTablet) 13f else 12f
                isAllCaps = false
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setOnClickListener {
                    if (index != 1) editingDraft = null
                    screen = index
                    renderScreen()
                }
            }.also { btn ->
                val p = LinearLayout.LayoutParams(
                    if (isTablet) UiTheme.dp(this, 136) else 0,
                    UiTheme.dp(this, 40),
                    if (isTablet) 0f else 1f
                ).apply {
                    if (index > 0) leftMargin = UiTheme.dp(this@MainActivity, 3)
                }
                navWrapper.addView(btn, p)
            }
        }

        if (isTablet) {
            header.addView(navWrapper)
            root.addView(header)
        } else {
            root.addView(header)
            val navContainer = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(UiTheme.dp(this@MainActivity, 18), 0, UiTheme.dp(this@MainActivity, 18), UiTheme.dp(this@MainActivity, 12))
            }
            navContainer.addView(navWrapper, LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT))
            root.addView(navContainer)
        }

        val divider = View(this).apply { setBackgroundColor(UiTheme.panelBorder) }
        root.addView(divider, LinearLayout.LayoutParams(-1, UiTheme.dp(this, 1)))

        scrollInner.addView(body, LinearLayout.LayoutParams(contentMaxWidth, ViewGroup.LayoutParams.WRAP_CONTENT))
        scroll.addView(scrollInner, LinearLayout.LayoutParams(-1, -1))
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        setContentView(root)
    }

    private fun renderScreen() {
        if (!::body.isInitialized) return
        navButtons.forEachIndexed { i, b ->
            val isSelected = i == screen
            b.setTextColor(if (isSelected) Color.WHITE else UiTheme.textMuted)
            b.background = if (isSelected) {
                UiTheme.roundedDrawable(this, UiTheme.mint, 0, 0, UiTheme.dp(this, 10).toFloat())
            } else {
                UiTheme.roundedDrawable(this, Color.TRANSPARENT, 0, 0, UiTheme.dp(this, 10).toFloat())
            }
        }

        body.removeAllViews()
        val cluster = currentClusterSnapshot()
        val allConfigs = ServerRepository.loadAll(this)
        if (allConfigs.none { it.id == selectedServerId }) {
            selectedServerId = allConfigs.first().id
            ServerRepository.setSelectedId(this, selectedServerId)
        }

        when (screen) {
            0 -> dashboardView.render(
                container = body,
                isTablet = isTablet,
                cluster = cluster,
                selectedServerId = selectedServerId,
                onSelectServer = { id ->
                    selectedServerId = id
                    ServerRepository.setSelectedId(this, id)
                    dashboardView.update(currentClusterSnapshot(), selectedServerId, isTablet)
                },
                onToggleServer = { id, currentlyRunning ->
                    if (currentlyRunning) stopServerInstance(id) else startServerInstance(id, showDashboard = false)
                },
                onEditServer = { id ->
                    editingDraft = null
                    selectedServerId = id
                    ServerRepository.setSelectedId(this, id)
                    screen = 1
                    renderScreen()
                },
                onCreateServer = {
                    editingDraft = ServerRepository.createDraft(this, suggestNextDistinctType(allConfigs))
                    screen = 1
                    renderScreen()
                },
                onStartAll = { startAllServers() },
                onStopAll = { stopAllServers() }
            )
            1 -> {
                val targetConfig = editingDraft ?: allConfigs.firstOrNull { it.id == selectedServerId } ?: allConfigs.first()
                setupView.render(
                    container = body,
                    isTablet = isTablet,
                    allServers = allConfigs,
                    editingConfig = targetConfig,
                    isNewDraft = editingDraft != null,
                    onSelectInstance = { id ->
                        editingDraft = null
                        selectedServerId = id
                        ServerRepository.setSelectedId(this, id)
                        renderScreen()
                    },
                    onCreateNewDraft = {
                        editingDraft = ServerRepository.createDraft(this, suggestNextDistinctType(allConfigs))
                        renderScreen()
                    }
                )
            }
            2 -> updatesView.render(body)
            else -> settingsView.render(
                container = body,
                isTablet = isTablet,
                totalServersCount = cluster.totalCount,
                activeServersCount = cluster.activeCount
            )
        }
    }

    /**
     * Sugere automaticamente um tipo de servidor complementar ainda não criado pelo usuário.
     */
    private fun suggestNextDistinctType(existing: List<ServerConfig>): String {
        val usedTypes = existing.map { it.type }.toSet()
        val preferredOrder = listOf("ftp", "drive", "streaming", "gallery", "clipboard", "chat", "dropzone", "webhook", "proxy", "monitor", "site", "files", "api", "web")
        return preferredOrder.firstOrNull { it !in usedTypes } ?: "ftp"
    }

    /**
     * Provisiona ou inicia rapidamente um servidor especializado em 1 toque a partir da tela de Ajustes.
     */
    private fun quickProvisionServer(typeId: String) {
        val existing = ServerRepository.loadAll(this).firstOrNull { it.type == typeId }
        val target = if (existing != null) {
            existing
        } else {
            val draft = ServerRepository.createDraft(this, typeId)
            ServerRepository.upsert(this, draft)
            draft
        }
        selectedServerId = target.id
        ServerRepository.setSelectedId(this, target.id)
        startServerInstance(target.id, showDashboard = true)
        Toast.makeText(this, "Servidor '${target.name}' ativo na porta ${target.port}!", Toast.LENGTH_SHORT).show()
    }

    fun startServerInstance(serverId: String, showDashboard: Boolean = true) {
        val intent = Intent(this, ServerService::class.java)
            .setAction(ServerService.ACTION_START_INSTANCE)
            .putExtra(ServerService.EXTRA_SERVER_ID, serverId)
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent) else startService(intent)
        if (showDashboard) {
            screen = 0
            renderScreen()
        }
        handler.postDelayed({ if (screen == 0) dashboardView.update(currentClusterSnapshot(), selectedServerId, isTablet) }, 250)
    }

    fun stopServerInstance(serverId: String) {
        startService(
            Intent(this, ServerService::class.java)
                .setAction(ServerService.ACTION_STOP_INSTANCE)
                .putExtra(ServerService.EXTRA_SERVER_ID, serverId)
        )
        handler.postDelayed({ if (screen == 0) dashboardView.update(currentClusterSnapshot(), selectedServerId, isTablet) }, 250)
    }

    fun startAllServers() {
        val intent = Intent(this, ServerService::class.java).setAction(ServerService.ACTION_START_ALL)
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent) else startService(intent)
        handler.postDelayed({ if (screen == 0) dashboardView.update(currentClusterSnapshot(), selectedServerId, isTablet) }, 300)
    }

    fun stopAllServers() {
        startService(Intent(this, ServerService::class.java).setAction(ServerService.ACTION_STOP_ALL))
        handler.postDelayed({ if (screen == 0) dashboardView.update(currentClusterSnapshot(), selectedServerId, isTablet) }, 250)
    }

    private fun restartAllRunningServers() {
        val runningIds = service?.clusterSnapshot()?.instances?.filter { it.running }?.map { it.id }.orEmpty()
        runningIds.forEach { id -> startServerInstance(id, showDashboard = false) }
    }

    fun clearBlockedIps() {
        service?.clearBlockedIps()
    }

    private fun applyKeepScreenOn() {
        if (prefs.getBoolean("keep_screen", false)) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    @Suppress("DEPRECATION")
    private fun registerInstallReceiver(filter: IntentFilter) {
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(installReceiver, filter, RECEIVER_NOT_EXPORTED)
        else registerReceiver(installReceiver, filter)
        releaseReceiverRegistered = true
    }
}
