package com.andserver

import android.app.Activity
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/**
 * Painel de Controle (Dashboard) moderno com Design System Liquid Glass.
 * Exibe status online/offline, endereços LAN/WAN, telemetria de hardware (RAM/Disco/Bateria),
 * métricas de tráfego em tempo real, diálogo com QR Code e comandos WebDAV.
 */
class DashboardView(private val activity: Activity) {

    private val metricViews = linkedMapOf<String, TextView>()
    private var statusBadgeContainer: LinearLayout? = null
    private var scopeBadgeContainer: LinearLayout? = null
    private var powerBadgeContainer: LinearLayout? = null
    private var dashboardTitle: TextView? = null
    private var dashboardAddressLan: TextView? = null
    private var dashboardAddressWan: TextView? = null
    private var wanAddressBox: View? = null
    private var dashboardAction: Button? = null
    private var dashboardQrBtn: Button? = null
    private var dashboardBrowseBtn: Button? = null
    private var dashboardLog: TextView? = null
    private var dashboardProfile: TextView? = null

    // Controles visuais de telemetria
    private var ramLabel: TextView? = null
    private var ramBarContainer: LinearLayout? = null
    private var storageLabel: TextView? = null
    private var storageBarContainer: LinearLayout? = null
    private var shieldLabel: TextView? = null
    private var unbanBtn: Button? = null

    private var activeFilter = "ALL"
    private var lastRawEvents: List<String> = emptyList()

    fun render(
        container: LinearLayout,
        isTablet: Boolean,
        snapshot: ServerSnapshot?,
        selectedScope: String,
        onStartStop: () -> Unit
    ) {
        container.removeAllViews()
        metricViews.clear()

        val port = snapshot?.port
        val active = snapshot?.running == true && port != null

        if (isTablet) {
            val columns = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }

            val leftCol = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            leftCol.addView(buildServerControlCard(active, isTablet, onStartStop))
            leftCol.addView(buildTelemetryCard(), UiTheme.marginTop(activity, 14))
            leftCol.addView(buildSecurityInfoCard(selectedScope), UiTheme.marginTop(activity, 14))

            val rightCol = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            rightCol.addView(buildMetricsSection(active, snapshot))
            rightCol.addView(buildLogsSection(), UiTheme.marginTop(activity, 14))

            columns.addView(leftCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.15f))
            columns.addView(View(activity), LinearLayout.LayoutParams(UiTheme.dp(activity, 18), 1))
            columns.addView(rightCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.35f))
            container.addView(columns)
        } else {
            container.addView(buildServerControlCard(active, isTablet, onStartStop))
            container.addView(buildTelemetryCard(), UiTheme.marginTop(activity, 14))
            container.addView(buildMetricsSection(active, snapshot), UiTheme.marginTop(activity, 14))
            container.addView(buildLogsSection(), UiTheme.marginTop(activity, 14))

            dashboardProfile = UiTheme.label(activity, "", 12, UiTheme.textSubtle).apply {
                setPadding(UiTheme.dp(activity, 4), UiTheme.dp(activity, 14), UiTheme.dp(activity, 4), 0)
                gravity = Gravity.CENTER_HORIZONTAL
            }
            container.addView(dashboardProfile)
        }
    }

    private fun buildServerControlCard(active: Boolean, isTablet: Boolean, onStartStop: () -> Unit): View {
        return UiTheme.glassCard(activity, 20).apply {
            val statusHeader = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            statusBadgeContainer = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
            statusHeader.addView(statusBadgeContainer)

            scopeBadgeContainer = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(UiTheme.dp(activity, 8), 0, 0, 0)
            }
            statusHeader.addView(scopeBadgeContainer)

            powerBadgeContainer = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(UiTheme.dp(activity, 8), 0, 0, 0)
            }
            statusHeader.addView(powerBadgeContainer)

            val spacer = View(activity)
            statusHeader.addView(spacer, LinearLayout.LayoutParams(0, 1, 1f))

            val secureChip = UiTheme.label(activity, "🔒 TLS 1.3", 11, UiTheme.textSubtle)
            statusHeader.addView(secureChip)
            addView(statusHeader)

            dashboardTitle = UiTheme.label(activity, "", if (isTablet) 21 else 19, UiTheme.textPrimary, bold = true).apply {
                setPadding(0, UiTheme.dp(activity, 14), 0, UiTheme.dp(activity, 4))
            }
            addView(dashboardTitle)

            // Caixa de Endereço Local (LAN)
            val lanBox = UiTheme.glassInner(activity, 14).apply {
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    val url = dashboardAddressLan?.tag as? String
                    if (!url.isNullOrEmpty()) copyToClipboard("Endereço Local", url)
                }
            }
            lanBox.addView(UiTheme.label(activity, "ENDEREÇO NA REDE LOCAL (TOQUE P/ COPIAR)", 10, UiTheme.mint, bold = true))
            dashboardAddressLan = TextView(activity).apply {
                textSize = if (isTablet) 15f else 14f
                setTextColor(Color.WHITE)
                typeface = Typeface.MONOSPACE
                setPadding(0, UiTheme.dp(activity, 5), 0, 0)
                setTextIsSelectable(true)
            }
            lanBox.addView(dashboardAddressLan)
            addView(lanBox, UiTheme.marginTop(activity, 10))

            // Caixa de Endereço Público / WAN
            val wanBox = UiTheme.glassInner(activity, 14).apply {
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    val url = dashboardAddressWan?.tag as? String
                    if (!url.isNullOrEmpty()) copyToClipboard("Endereço Internet", url)
                }
            }
            wanBox.addView(UiTheme.label(activity, "ENDEREÇO NA INTERNET (GLOBAL / WAN)", 10, UiTheme.skyBlue, bold = true))
            dashboardAddressWan = TextView(activity).apply {
                textSize = if (isTablet) 15f else 14f
                setTextColor(Color.WHITE)
                typeface = Typeface.MONOSPACE
                setPadding(0, UiTheme.dp(activity, 5), 0, 0)
                setTextIsSelectable(true)
            }
            wanBox.addView(dashboardAddressWan)
            wanAddressBox = wanBox
            addView(wanBox, UiTheme.marginTop(activity, 8))

            // Linha com Botões de Ação
            val actionRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }

            dashboardAction = Button(activity).apply {
                textSize = 13f
                isAllCaps = false
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                setOnClickListener { onStartStop() }
            }
            actionRow.addView(dashboardAction, LinearLayout.LayoutParams(0, UiTheme.dp(activity, 48), 1.2f))

            dashboardQrBtn = UiTheme.glassButton(activity, "📱 QR CODE", isPrimary = false) {
                val currentUrl = dashboardAddressLan?.tag as? String ?: ""
                if (currentUrl.isNotEmpty()) {
                    showQrDialog(currentUrl)
                } else {
                    Toast.makeText(activity, "Inicie o servidor para exibir o QR Code", Toast.LENGTH_SHORT).show()
                }
            }
            actionRow.addView(
                dashboardQrBtn,
                LinearLayout.LayoutParams(0, UiTheme.dp(activity, 48), 0.9f).apply {
                    leftMargin = UiTheme.dp(activity, 8)
                }
            )

            dashboardBrowseBtn = UiTheme.glassButton(activity, "🌐 ABRIR", isPrimary = false) {
                val currentUrl = dashboardAddressLan?.tag as? String ?: ""
                if (currentUrl.isNotEmpty()) {
                    try {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(currentUrl))
                        activity.startActivity(intent)
                    } catch (_: Exception) {
                        Toast.makeText(activity, "Navegador padrão não disponível", Toast.LENGTH_SHORT).show()
                    }
                } else {
                    Toast.makeText(activity, "Inicie o servidor antes de abrir no navegador", Toast.LENGTH_SHORT).show()
                }
            }
            actionRow.addView(
                dashboardBrowseBtn,
                LinearLayout.LayoutParams(0, UiTheme.dp(activity, 48), 0.7f).apply {
                    leftMargin = UiTheme.dp(activity, 8)
                }
            )

            addView(actionRow, UiTheme.marginTop(activity, 14))
        }
    }

    /**
     * Cartão de Telemetria de Hardware com Design Liquid Glass (RAM, Armazenamento e Bateria).
     */
    private fun buildTelemetryCard(): View = UiTheme.glassCard(activity, 18).apply {
        val titleRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        titleRow.addView(UiTheme.label(activity, "⚡ TELEMETRIA DE HARDWARE & SISTEMA", 11, UiTheme.violet, bold = true))
        val spacer = View(activity)
        titleRow.addView(spacer, LinearLayout.LayoutParams(0, 1, 1f))
        shieldLabel = UiTheme.label(activity, "Escudo Ativo", 11, UiTheme.mint, bold = true)
        titleRow.addView(shieldLabel)
        addView(titleRow)

        // Monitor de Memória RAM
        ramLabel = UiTheme.label(activity, "RAM: Carregando...", 12, UiTheme.textPrimary).apply {
            setPadding(0, UiTheme.dp(activity, 10), 0, UiTheme.dp(activity, 4))
        }
        addView(ramLabel)
        ramBarContainer = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        addView(ramBarContainer)

        // Monitor de Armazenamento
        storageLabel = UiTheme.label(activity, "Armazenamento: Carregando...", 12, UiTheme.textPrimary).apply {
            setPadding(0, UiTheme.dp(activity, 10), 0, UiTheme.dp(activity, 4))
        }
        addView(storageLabel)
        storageBarContainer = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        addView(storageBarContainer)
    }

    private fun buildSecurityInfoCard(selectedScope: String): View = UiTheme.glassCard(activity, 18).apply {
        val prefs = activity.getSharedPreferences("andserver", Context.MODE_PRIVATE)
        addView(UiTheme.label(activity, "PERFIL, REDE E SEGURANÇA", 11, UiTheme.textSubtle, bold = true))
        val configName = ServerProfiles.nameOf(prefs.getString("type", "web") ?: "web")
        val scopeName = if (selectedScope == "internet") "Toda a Internet (Público)" else "Rede Local (LAN)"
        dashboardProfile = UiTheme.label(
            activity,
            "Perfil: $configName\nModo de Rede: $scopeName\nPorta: ${prefs.getInt("port", ServerService.DEFAULT_TLS_PORT)}\nProtocolo: HTTPS / TLS 1.3\nEscudo Força Bruta: Ativo (Auto-Ban)",
            13, UiTheme.textMuted
        ).apply {
            setPadding(0, UiTheme.dp(activity, 8), 0, 0)
            setLineSpacing(UiTheme.dp(activity, 4).toFloat(), 1f)
        }
        addView(dashboardProfile)
    }

    private fun buildMetricsSection(active: Boolean, snapshot: ServerSnapshot?): View {
        val container = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        container.addView(
            UiTheme.label(activity, "ATIVIDADE DO SERVIDOR", 11, UiTheme.mint, bold = true).apply {
                setPadding(UiTheme.dp(activity, 2), 0, 0, UiTheme.dp(activity, 8))
            }
        )

        val statsCard = UiTheme.glassCard(activity, 18)
        val uptime = if (active) FormatUtils.formatDuration(System.currentTimeMillis() - (snapshot?.startedAt ?: 0)) else "—"

        val row1 = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        row1.addView(createMetric("REQUISIÇÕES", snapshot?.requests?.toString() ?: "0"), LinearLayout.LayoutParams(0, -2, 1f))
        row1.addView(createMetric("CONEXÕES ATIVAS", snapshot?.clients?.toString() ?: "0"), LinearLayout.LayoutParams(0, -2, 1f))
        statsCard.addView(row1)

        val row2 = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, UiTheme.dp(activity, 14), 0, 0)
        }
        row2.addView(createMetric("ARQUIVOS HOSPEDADOS", snapshot?.files?.toString() ?: "0"), LinearLayout.LayoutParams(0, -2, 1f))
        row2.addView(createMetric("TEMPO ATIVO", uptime), LinearLayout.LayoutParams(0, -2, 1f))
        statsCard.addView(row2)

        val row3 = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, UiTheme.dp(activity, 14), 0, 0)
        }
        row3.addView(createMetric("DADOS RECEBIDOS", FormatUtils.formatBytes(snapshot?.bytesReceived ?: 0)), LinearLayout.LayoutParams(0, -2, 1f))
        row3.addView(createMetric("DADOS ENVIADOS", FormatUtils.formatBytes(snapshot?.bytesSent ?: 0)), LinearLayout.LayoutParams(0, -2, 1f))
        statsCard.addView(row3)

        container.addView(statsCard)
        return container
    }

    private fun createMetric(title: String, value: String): View {
        return LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(UiTheme.label(activity, title, 10, UiTheme.textSubtle, bold = true))
            val v = UiTheme.label(activity, value, 18, UiTheme.textPrimary, bold = true).apply {
                setPadding(0, UiTheme.dp(activity, 2), 0, 0)
            }
            metricViews[title] = v
            addView(v)
        }
    }

    private fun buildLogsSection(): View {
        return LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            val headerRow = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            headerRow.addView(UiTheme.label(activity, "LOG DE CONEXÕES EM TEMPO REAL", 11, UiTheme.textSubtle, bold = true))
            val spacer = View(activity)
            headerRow.addView(spacer, LinearLayout.LayoutParams(0, 1, 1f))

            val copyLogBtn = UiTheme.label(activity, "Copiar Tudo", 11, UiTheme.mint, bold = true).apply {
                isClickable = true
                isFocusable = true
                setPadding(UiTheme.dp(activity, 8), UiTheme.dp(activity, 4), UiTheme.dp(activity, 4), UiTheme.dp(activity, 4))
                setOnClickListener {
                    val logs = lastRawEvents.joinToString("\n")
                    if (logs.isNotEmpty()) {
                        copyToClipboard("Logs do Servidor", logs)
                    } else {
                        Toast.makeText(activity, "Nenhum log para copiar", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            headerRow.addView(copyLogBtn)
            addView(headerRow)

            // Pílulas de filtro de logs
            val filterRow = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, UiTheme.dp(activity, 8), 0, UiTheme.dp(activity, 8))
            }
            val filters = listOf("ALL" to "Todos", "ERRORS" to "Erros", "MEDIA" to "Mídia", "FILES" to "Arquivos")
            filters.forEach { (key, label) ->
                val btn = Button(activity).apply {
                    text = label
                    textSize = 10f
                    isAllCaps = false
                    typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                    setTextColor(if (activeFilter == key) Color.WHITE else UiTheme.textSubtle)
                    background = UiTheme.roundedDrawable(
                        activity,
                        if (activeFilter == key) UiTheme.mintDark else UiTheme.glassInnerBg,
                        if (activeFilter == key) UiTheme.mint else UiTheme.glassInnerBorder,
                        UiTheme.dp(activity, 1),
                        UiTheme.dp(activity, 10).toFloat()
                    )
                    setOnClickListener {
                        activeFilter = key
                        refreshLogsView()
                    }
                }
                filterRow.addView(btn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, UiTheme.dp(activity, 28)).apply {
                    rightMargin = UiTheme.dp(activity, 6)
                })
            }
            addView(filterRow)

            val logCard = UiTheme.glassCard(activity, 14).apply {
                dashboardLog = TextView(activity).apply {
                    textSize = 12f
                    typeface = Typeface.MONOSPACE
                    setTextColor(UiTheme.textMuted)
                    setLineSpacing(UiTheme.dp(activity, 3).toFloat(), 1f)
                    setTextIsSelectable(true)
                }
                addView(dashboardLog)
            }
            addView(logCard)
        }
    }

    private fun refreshLogsView() {
        val filtered = when (activeFilter) {
            "ERRORS" -> lastRawEvents.filter { it.contains("404") || it.contains("500") || it.contains("401") || it.contains("429") || it.contains("recusada") || it.contains("Falha") }
            "MEDIA" -> lastRawEvents.filter { it.contains(".mp4") || it.contains(".mkv") || it.contains(".mp3") || it.contains("/stream") || it.contains("206 Partial") }
            "FILES" -> lastRawEvents.filter { it.contains("/files/") || it.contains("Upload") || it.contains("DAV") }
            else -> lastRawEvents
        }
        dashboardLog?.text = if (filtered.isEmpty()) {
            "Nenhuma requisição recebida com o filtro selecionado."
        } else {
            filtered.take(10).joinToString("\n\n")
        }
    }

    fun update(snapshot: ServerSnapshot?, selectedScope: String, selectedType: String, isTablet: Boolean) {
        val port = snapshot?.port
        val active = snapshot?.running == true && port != null
        val isInternet = selectedScope == "internet"
        val prefs = activity.getSharedPreferences("andserver", Context.MODE_PRIVATE)

        statusBadgeContainer?.removeAllViews()
        val statusBadge = UiTheme.liquidBadge(
            activity,
            if (active) "ONLINE" else "PARADO",
            if (active) UiTheme.mint else UiTheme.amber,
            if (active) UiTheme.mintDark else UiTheme.amberDark
        )
        statusBadgeContainer?.addView(statusBadge)

        scopeBadgeContainer?.removeAllViews()
        val scopeBadge = UiTheme.liquidBadge(
            activity,
            if (isInternet) "WAN / PÚBLICO" else "REDE LOCAL",
            if (isInternet) UiTheme.skyBlue else UiTheme.mint,
            if (isInternet) UiTheme.skyBlueDark else UiTheme.mintDark
        )
        scopeBadgeContainer?.addView(scopeBadge)

        val powerInfo = snapshot?.powerProfile.orEmpty()
        powerBadgeContainer?.removeAllViews()
        if (powerInfo.isNotEmpty()) {
            val powerBadge = UiTheme.liquidBadge(
                activity,
                if (snapshot?.batteryTemp ?: 0f > 0) "%.1f°C".format(snapshot!!.batteryTemp) else "⚡ MODO INTELIGENTE",
                UiTheme.violet,
                UiTheme.violetDark
            )
            powerBadgeContainer?.addView(powerBadge)
        }

        dashboardTitle?.text = if (active) {
            "Servidor Ativo em HTTPS (Porta $port)"
        } else {
            "Servidor Parado (Pronto para Iniciar)"
        }

        val lanIp = FormatUtils.getLanAddress()
        val lanUrl = if (active) "https://$lanIp:$port" else "https://$lanIp:${prefs.getInt("port", ServerService.DEFAULT_TLS_PORT)}"
        dashboardAddressLan?.apply {
            text = if (active) lanUrl else "$lanUrl  (offline)"
            tag = if (active) lanUrl else ""
        }

        wanAddressBox?.visibility = if (isInternet) View.VISIBLE else View.GONE
        if (isInternet) {
            val publicIp = snapshot?.publicIp
            val wanUrl = if (active && !publicIp.isNullOrEmpty()) "https://$publicIp:$port" else null
            dashboardAddressWan?.apply {
                text = when {
                    active && wanUrl != null -> wanUrl
                    active && publicIp == null -> "Detectando IP público externo..."
                    else -> "Inicie o servidor para expor à internet."
                }
                tag = wanUrl
            }
        }

        dashboardAction?.apply {
            text = if (active) "PARAR SERVIDOR" else "INICIAR SERVIDOR"
            setTextColor(Color.WHITE)
            background = if (active) {
                UiTheme.roundedDrawable(activity, UiTheme.rose, 0, 0, UiTheme.dp(activity, 14).toFloat())
            } else {
                android.graphics.drawable.GradientDrawable(
                    android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
                    intArrayOf(UiTheme.mint, UiTheme.skyBlue)
                ).apply {
                    cornerRadius = UiTheme.dp(activity, 14).toFloat()
                }
            }
        }

        // Atualização de telemetria de hardware
        val ramTotal = snapshot?.ramTotalBytes ?: 0L
        val ramUsed = snapshot?.ramUsedBytes ?: 0L
        if (ramTotal > 0) {
            val ramPercent = ((ramUsed * 100) / ramTotal).toInt()
            ramLabel?.text = "RAM: ${FormatUtils.formatBytes(ramUsed)} usados de ${FormatUtils.formatBytes(ramTotal)} ($ramPercent%)"
            ramBarContainer?.removeAllViews()
            ramBarContainer?.addView(UiTheme.liquidProgressBar(
                activity,
                ramPercent,
                if (ramPercent > 85) UiTheme.rose else if (ramPercent > 70) UiTheme.amber else UiTheme.violet
            ))
        }

        val storageTotal = snapshot?.storageTotalBytes ?: 0L
        val storageFree = snapshot?.storageFreeBytes ?: 0L
        if (storageTotal > 0) {
            val storageUsed = storageTotal - storageFree
            val storagePercent = ((storageUsed * 100) / storageTotal).toInt()
            storageLabel?.text = "Armazenamento: ${FormatUtils.formatBytes(storageFree)} livres de ${FormatUtils.formatBytes(storageTotal)}"
            storageBarContainer?.removeAllViews()
            storageBarContainer?.addView(UiTheme.liquidProgressBar(
                activity,
                storagePercent,
                if (storagePercent > 90) UiTheme.rose else UiTheme.skyBlue
            ))
        }

        val blockedCount = snapshot?.blockedIpsCount ?: 0
        shieldLabel?.text = if (blockedCount > 0) "⚠️ $blockedCount IPs bloqueados" else "🛡️ Escudo Ativo (0 Bans)"
        shieldLabel?.setTextColor(if (blockedCount > 0) UiTheme.amber else UiTheme.mint)

        metricViews["REQUISIÇÕES"]?.text = snapshot?.requests?.toString() ?: "0"
        metricViews["CONEXÕES ATIVAS"]?.text = snapshot?.clients?.toString() ?: "0"
        metricViews["ARQUIVOS HOSPEDADOS"]?.text = snapshot?.files?.toString() ?: "0"
        metricViews["TEMPO ATIVO"]?.text = if (active && snapshot != null) FormatUtils.formatDuration(System.currentTimeMillis() - snapshot.startedAt) else "—"
        metricViews["DADOS RECEBIDOS"]?.text = FormatUtils.formatBytes(snapshot?.bytesReceived ?: 0)
        metricViews["DADOS ENVIADOS"]?.text = FormatUtils.formatBytes(snapshot?.bytesSent ?: 0)

        lastRawEvents = snapshot?.recentEvents.orEmpty()
        refreshLogsView()

        val configName = ServerProfiles.nameOf(selectedType)
        val storageLoc = if (snapshot?.storageLocation == "external") "SD/Externo" else "Interno"
        dashboardProfile?.text = "Perfil: $configName · Modo: ${if (isInternet) "Internet" else "Local"} · Armazenamento: $storageLoc\n$powerInfo · Porta ${prefs.getInt("port", ServerService.DEFAULT_TLS_PORT)} · HTTPS"
    }

    private fun showQrDialog(url: String) {
        val dialog = Dialog(activity)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val view = UiTheme.glassCard(activity, 24).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            val pad = UiTheme.dp(activity, 20)
            setPadding(pad, pad, pad, pad)
        }

        view.addView(UiTheme.label(activity, "Conectar via QR Code", 18, UiTheme.textPrimary, bold = true))
        view.addView(UiTheme.label(activity, "Aponte a câmera de outro celular, tablet ou PC na mesma rede:", 13, UiTheme.textMuted).apply {
            setPadding(0, UiTheme.dp(activity, 4), 0, UiTheme.dp(activity, 14))
            gravity = Gravity.CENTER_HORIZONTAL
        })

        val matrix = QrGenerator.encode(url)
        val bitmap = QrGenerator.toBitmap(matrix, UiTheme.dp(activity, 220))
        val qrImage = ImageView(activity).apply {
            setImageBitmap(bitmap)
            background = UiTheme.roundedDrawable(activity, Color.WHITE, 0, 0, UiTheme.dp(activity, 14).toFloat())
            val p = UiTheme.dp(activity, 10)
            setPadding(p, p, p, p)
        }
        view.addView(qrImage, LinearLayout.LayoutParams(UiTheme.dp(activity, 230), UiTheme.dp(activity, 230)))

        val urlText = TextView(activity).apply {
            text = url
            textSize = 13f
            typeface = Typeface.MONOSPACE
            setTextColor(UiTheme.mint)
            setPadding(0, UiTheme.dp(activity, 12), 0, UiTheme.dp(activity, 10))
            gravity = Gravity.CENTER_HORIZONTAL
        }
        view.addView(urlText)

        // Comandos de montagem WebDAV para Windows e Mac
        val cmdBox = UiTheme.glassInner(activity, 12).apply {
            addView(UiTheme.label(activity, "COMANDO WEBDAV (WINDOWS / MAC):", 9, UiTheme.skyBlue, bold = true))
            val cmd = "net use Z: $url"
            val cmdTxt = TextView(activity).apply {
                text = cmd
                textSize = 11f
                typeface = Typeface.MONOSPACE
                setTextColor(Color.WHITE)
                setPadding(0, UiTheme.dp(activity, 4), 0, 0)
                isClickable = true
                setOnClickListener { copyToClipboard("Comando WebDAV", cmd) }
            }
            addView(cmdTxt)
        }
        view.addView(cmdBox, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val btnRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, UiTheme.dp(activity, 12), 0, 0)
        }

        val shareBtn = UiTheme.glassButton(activity, "COMPARTILHAR", isPrimary = true, primaryColor = UiTheme.mint) {
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "Acesse meu Servidor AndServer")
                putExtra(Intent.EXTRA_TEXT, "Conecte-se ao meu servidor AndServer: $url")
            }
            activity.startActivity(Intent.createChooser(shareIntent, "Compartilhar Conexão AndServer"))
        }
        btnRow.addView(shareBtn, LinearLayout.LayoutParams(0, UiTheme.dp(activity, 44), 1.2f))

        val closeBtn = UiTheme.glassButton(activity, "FECHAR", isPrimary = false) { dialog.dismiss() }
        btnRow.addView(closeBtn, LinearLayout.LayoutParams(0, UiTheme.dp(activity, 44), 0.8f).apply {
            leftMargin = UiTheme.dp(activity, 8)
        })

        view.addView(btnRow, LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT))

        dialog.setContentView(view)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.show()
    }

    private fun copyToClipboard(label: String, text: String) {
        val clip = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clip.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(activity, "$label copiado para a área de transferência!", Toast.LENGTH_SHORT).show()
    }
}
