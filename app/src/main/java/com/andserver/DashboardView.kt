package com.andserver

import android.app.Activity
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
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
 * Painel de Controle Multi-Servidor (Dashboard) com Design System Liquid Glass.
 * Permite iniciar/parar múltiplos servidores simultâneos de tipos distintos no mesmo aparelho,
 * alternar entre instâncias para inspecionar URLs LAN/WAN, QR Codes, métricas e logs,
 * além de acompanhar telemetria consolidada do cluster.
 */
class DashboardView(private val activity: Activity) {

    private val metricViews = linkedMapOf<String, TextView>()
    private var clusterStatusBadgeBox: LinearLayout? = null
    private var clusterSummarySubtitle: TextView? = null
    private var instancesListContainer: LinearLayout? = null
    private var lastRosterSignature: String = ""

    private var statusBadgeContainer: LinearLayout? = null
    private var scopeBadgeContainer: LinearLayout? = null
    private var powerBadgeContainer: LinearLayout? = null
    private var protocolChip: TextView? = null
    private var dashboardTitle: TextView? = null
    private var dashboardSubtitle: TextView? = null
    private var dashboardAddressLan: TextView? = null
    private var dashboardAddressWan: TextView? = null
    private var wanAddressBox: View? = null
    private var dashboardAction: Button? = null
    private var dashboardQrBtn: Button? = null
    private var dashboardBrowseBtn: Button? = null
    private var dashboardLog: TextView? = null
    private var dashboardProfile: TextView? = null
    private var clusterTotalsBanner: TextView? = null

    private var ramLabel: TextView? = null
    private var ramBarContainer: LinearLayout? = null
    private var storageLabel: TextView? = null
    private var storageBarContainer: LinearLayout? = null
    private var shieldLabel: TextView? = null

    private var activeFilter = "SELECTED"
    private var filterButtons = linkedMapOf<String, Button>()
    private var lastSelectedEvents: List<String> = emptyList()
    private var lastClusterEvents: List<String> = emptyList()
    private var currentSelectedSnapshot: ServerSnapshot? = null

    private var cbSelectServer: ((String) -> Unit)? = null
    private var cbToggleServer: ((String, Boolean) -> Unit)? = null
    private var cbEditServer: ((String) -> Unit)? = null
    private var cbCreateServer: (() -> Unit)? = null
    private var cbStartAll: (() -> Unit)? = null
    private var cbStopAll: (() -> Unit)? = null

    fun render(
        container: LinearLayout,
        isTablet: Boolean,
        cluster: ClusterSnapshot,
        selectedServerId: String,
        onSelectServer: (String) -> Unit,
        onToggleServer: (String, Boolean) -> Unit,
        onEditServer: (String) -> Unit,
        onCreateServer: () -> Unit,
        onStartAll: () -> Unit,
        onStopAll: () -> Unit
    ) {
        container.removeAllViews()
        metricViews.clear()
        filterButtons.clear()
        lastRosterSignature = ""

        cbSelectServer = onSelectServer
        cbToggleServer = onToggleServer
        cbEditServer = onEditServer
        cbCreateServer = onCreateServer
        cbStartAll = onStartAll
        cbStopAll = onStopAll

        val selected = cluster.instances.firstOrNull { it.id == selectedServerId } ?: cluster.instances.firstOrNull()
        val active = selected?.running == true

        if (isTablet) {
            val columns = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }

            val leftCol = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            leftCol.addView(buildMultiServerRosterCard())
            leftCol.addView(buildServerControlCard(isTablet), UiTheme.marginTop(activity, 14))
            leftCol.addView(buildTelemetryCard(), UiTheme.marginTop(activity, 14))

            val rightCol = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            rightCol.addView(buildMetricsSection(active, selected))
            rightCol.addView(buildLogsSection(), UiTheme.marginTop(activity, 14))
            rightCol.addView(buildSecurityInfoCard(), UiTheme.marginTop(activity, 14))

            columns.addView(leftCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.18f))
            columns.addView(View(activity), LinearLayout.LayoutParams(UiTheme.dp(activity, 18), 1))
            columns.addView(rightCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.25f))
            container.addView(columns)
        } else {
            container.addView(buildMultiServerRosterCard())
            container.addView(buildServerControlCard(isTablet), UiTheme.marginTop(activity, 14))
            container.addView(buildTelemetryCard(), UiTheme.marginTop(activity, 14))
            container.addView(buildMetricsSection(active, selected), UiTheme.marginTop(activity, 14))
            container.addView(buildLogsSection(), UiTheme.marginTop(activity, 14))

            dashboardProfile = UiTheme.label(activity, "", 12, UiTheme.textSubtle).apply {
                setPadding(UiTheme.dp(activity, 4), UiTheme.dp(activity, 14), UiTheme.dp(activity, 4), 0)
                gravity = Gravity.CENTER_HORIZONTAL
            }
            container.addView(dashboardProfile)
        }

        update(cluster, selectedServerId, isTablet)
    }

    /**
     * Cartão Orquestrador de Múltiplos Servidores Simultâneos.
     */
    private fun buildMultiServerRosterCard(): View = UiTheme.glassCard(activity, 20).apply {
        val headerRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val titleCol = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleCol.addView(UiTheme.label(activity, "🖧 SERVIDORES NO DISPOSITIVO", 11, UiTheme.mint, bold = true))
        clusterSummarySubtitle = UiTheme.label(activity, "Toque em um servidor para inspecionar ou controle individualmente", 12, UiTheme.textMuted).apply {
            setPadding(0, UiTheme.dp(activity, 2), 0, 0)
        }
        titleCol.addView(clusterSummarySubtitle)
        headerRow.addView(titleCol)

        clusterStatusBadgeBox = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        headerRow.addView(clusterStatusBadgeBox)
        addView(headerRow)

        // Barra de ações em lote (+ Novo, Iniciar Todos, Parar Todos)
        val bulkRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, UiTheme.dp(activity, 12), 0, UiTheme.dp(activity, 10))
        }

        val newBtn = UiTheme.glassButton(activity, "➕ NOVO", isPrimary = true, primaryColor = UiTheme.mint) {
            cbCreateServer?.invoke()
        }.apply {
            textSize = 11.5f
            setPadding(UiTheme.dp(activity, 10), UiTheme.dp(activity, 6), UiTheme.dp(activity, 10), UiTheme.dp(activity, 6))
        }
        bulkRow.addView(newBtn, LinearLayout.LayoutParams(0, UiTheme.dp(activity, 38), 1f))

        val startAllBtn = UiTheme.glassButton(activity, "▶ INICIAR TODOS", isPrimary = false) {
            cbStartAll?.invoke()
        }.apply {
            textSize = 11f
            setPadding(UiTheme.dp(activity, 8), UiTheme.dp(activity, 6), UiTheme.dp(activity, 8), UiTheme.dp(activity, 6))
        }
        bulkRow.addView(startAllBtn, LinearLayout.LayoutParams(0, UiTheme.dp(activity, 38), 1.25f).apply {
            leftMargin = UiTheme.dp(activity, 6)
        })

        val stopAllBtn = UiTheme.glassButton(activity, "⏹ PARAR TODOS", isPrimary = false) {
            cbStopAll?.invoke()
        }.apply {
            textSize = 11f
            setTextColor(UiTheme.rose)
            setPadding(UiTheme.dp(activity, 8), UiTheme.dp(activity, 6), UiTheme.dp(activity, 8), UiTheme.dp(activity, 6))
        }
        bulkRow.addView(stopAllBtn, LinearLayout.LayoutParams(0, UiTheme.dp(activity, 38), 1.15f).apply {
            leftMargin = UiTheme.dp(activity, 6)
        })
        addView(bulkRow)

        instancesListContainer = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        addView(instancesListContainer)
    }

    private fun populateServerRows(instances: List<ServerSnapshot>, selectedId: String) {
        val box = instancesListContainer ?: return
        box.removeAllViews()

        instances.forEachIndexed { idx, srv ->
            val isSelected = srv.id == selectedId
            val profile = ServerProfiles.get(srv.type)
            val borderColor = when {
                isSelected && srv.running -> UiTheme.mint
                isSelected -> UiTheme.skyBlue
                srv.running -> Color.argb(95, 16, 185, 129)
                else -> UiTheme.glassInnerBorder
            }
            val bgColor = if (isSelected) Color.argb(175, 22, 35, 58) else UiTheme.glassInnerBg

            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = UiTheme.roundedDrawable(
                    activity,
                    bgColor,
                    borderColor,
                    UiTheme.dp(activity, if (isSelected) 2 else 1),
                    UiTheme.dp(activity, 14).toFloat()
                )
                val padH = UiTheme.dp(activity, 12)
                val padV = UiTheme.dp(activity, 10)
                setPadding(padH, padV, padH, padV)
                isClickable = true
                isFocusable = true
                setOnClickListener { cbSelectServer?.invoke(srv.id) }
            }

            val infoCol = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }

            val topTitle = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val dotText = if (srv.running) "● " else "○ "
            val dotView = UiTheme.label(activity, dotText, 12, if (srv.running) UiTheme.mint else UiTheme.textSubtle, bold = true)
            topTitle.addView(dotView)
            topTitle.addView(UiTheme.label(activity, "${profile.icon} ${srv.name}", 14, UiTheme.textPrimary, bold = true))
            infoCol.addView(topTitle)

            val folderHint = if (srv.subFolder.isNotEmpty()) " · /${srv.subFolder}" else ""
            val scopeHint = if (srv.networkScope == "internet") "WAN" else "LAN"
            val metaLine = "${profile.shortName} · ${srv.scheme.uppercase()} :${srv.port} · $scopeHint$folderHint"
            infoCol.addView(UiTheme.label(activity, metaLine, 11, UiTheme.textMuted).apply {
                setPadding(0, UiTheme.dp(activity, 2), 0, 0)
            })
            row.addView(infoCol)

            val editBtn = Button(activity).apply {
                text = "⚙️"
                textSize = 12f
                background = UiTheme.roundedDrawable(activity, UiTheme.panel, UiTheme.panelBorder, UiTheme.dp(activity, 1), UiTheme.dp(activity, 10).toFloat())
                setPadding(0, 0, 0, 0)
                setOnClickListener { cbEditServer?.invoke(srv.id) }
            }
            row.addView(editBtn, LinearLayout.LayoutParams(UiTheme.dp(activity, 36), UiTheme.dp(activity, 34)).apply {
                leftMargin = UiTheme.dp(activity, 6)
            })

            val toggleBtn = Button(activity).apply {
                text = if (srv.running) "PARAR" else "INICIAR"
                textSize = 11f
                isAllCaps = false
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                setTextColor(Color.WHITE)
                background = UiTheme.roundedDrawable(
                    activity,
                    if (srv.running) UiTheme.rose else UiTheme.mint,
                    0,
                    0,
                    UiTheme.dp(activity, 10).toFloat()
                )
                setPadding(UiTheme.dp(activity, 10), 0, UiTheme.dp(activity, 10), 0)
                setOnClickListener { cbToggleServer?.invoke(srv.id, srv.running) }
            }
            row.addView(toggleBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, UiTheme.dp(activity, 34)).apply {
                leftMargin = UiTheme.dp(activity, 6)
            })

            box.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                if (idx > 0) topMargin = UiTheme.dp(activity, 8)
            })
        }
    }

    private fun buildServerControlCard(isTablet: Boolean): View {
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

            statusHeader.addView(View(activity), LinearLayout.LayoutParams(0, 1, 1f))

            protocolChip = UiTheme.label(activity, "🔒 TLS 1.3", 11, UiTheme.textSubtle, bold = true)
            statusHeader.addView(protocolChip)
            addView(statusHeader)

            dashboardTitle = UiTheme.label(activity, "", if (isTablet) 20 else 18, UiTheme.textPrimary, bold = true).apply {
                setPadding(0, UiTheme.dp(activity, 12), 0, UiTheme.dp(activity, 2))
            }
            addView(dashboardTitle)

            dashboardSubtitle = UiTheme.label(activity, "", 12, UiTheme.textMuted).apply {
                setPadding(0, 0, 0, UiTheme.dp(activity, 4))
            }
            addView(dashboardSubtitle)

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

            val actionRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }

            dashboardAction = Button(activity).apply {
                textSize = 12.5f
                isAllCaps = false
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                setOnClickListener {
                    val snap = currentSelectedSnapshot ?: return@setOnClickListener
                    cbToggleServer?.invoke(snap.id, snap.running)
                }
            }
            actionRow.addView(dashboardAction, LinearLayout.LayoutParams(0, UiTheme.dp(activity, 46), 1.2f))

            dashboardQrBtn = UiTheme.glassButton(activity, "📱 QR CODE", isPrimary = false) {
                val snap = currentSelectedSnapshot
                val currentUrl = dashboardAddressLan?.tag as? String ?: ""
                if (snap != null && currentUrl.isNotEmpty()) {
                    showQrDialog(currentUrl, snap)
                } else {
                    Toast.makeText(activity, "Inicie este servidor para gerar o QR Code", Toast.LENGTH_SHORT).show()
                }
            }
            actionRow.addView(dashboardQrBtn, LinearLayout.LayoutParams(0, UiTheme.dp(activity, 46), 0.9f).apply {
                leftMargin = UiTheme.dp(activity, 8)
            })

            dashboardBrowseBtn = UiTheme.glassButton(activity, "🌐 ABRIR", isPrimary = false) {
                val snap = currentSelectedSnapshot
                val currentUrl = dashboardAddressLan?.tag as? String ?: ""
                if (currentUrl.isEmpty()) {
                    Toast.makeText(activity, "Inicie este servidor antes de abrir", Toast.LENGTH_SHORT).show()
                } else if (snap?.scheme == "ftp") {
                    copyToClipboard("Endereço FTP", currentUrl)
                    Toast.makeText(activity, "URL FTP copiada! Cole no FileZilla ou Windows Explorer.", Toast.LENGTH_LONG).show()
                } else {
                    try {
                        activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(currentUrl)))
                    } catch (_: Exception) {
                        Toast.makeText(activity, "Navegador não disponível", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            actionRow.addView(dashboardBrowseBtn, LinearLayout.LayoutParams(0, UiTheme.dp(activity, 46), 0.75f).apply {
                leftMargin = UiTheme.dp(activity, 8)
            })

            addView(actionRow, UiTheme.marginTop(activity, 14))
        }
    }

    private fun buildTelemetryCard(): View = UiTheme.glassCard(activity, 18).apply {
        val titleRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        titleRow.addView(UiTheme.label(activity, "⚡ TELEMETRIA DE HARDWARE & SISTEMA", 11, UiTheme.violet, bold = true))
        titleRow.addView(View(activity), LinearLayout.LayoutParams(0, 1, 1f))
        shieldLabel = UiTheme.label(activity, "Escudo Ativo", 11, UiTheme.mint, bold = true)
        titleRow.addView(shieldLabel)
        addView(titleRow)

        ramLabel = UiTheme.label(activity, "RAM: Carregando...", 12, UiTheme.textPrimary).apply {
            setPadding(0, UiTheme.dp(activity, 10), 0, UiTheme.dp(activity, 4))
        }
        addView(ramLabel)
        ramBarContainer = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        addView(ramBarContainer)

        storageLabel = UiTheme.label(activity, "Armazenamento: Carregando...", 12, UiTheme.textPrimary).apply {
            setPadding(0, UiTheme.dp(activity, 10), 0, UiTheme.dp(activity, 4))
        }
        addView(storageLabel)
        storageBarContainer = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        addView(storageBarContainer)
    }

    private fun buildSecurityInfoCard(): View = UiTheme.glassCard(activity, 18).apply {
        addView(UiTheme.label(activity, "DETALHES DA INSTÂNCIA SELECIONADA", 11, UiTheme.textSubtle, bold = true))
        dashboardProfile = UiTheme.label(activity, "", 13, UiTheme.textMuted).apply {
            setPadding(0, UiTheme.dp(activity, 8), 0, 0)
            setLineSpacing(UiTheme.dp(activity, 4).toFloat(), 1f)
        }
        addView(dashboardProfile)
    }

    private fun buildMetricsSection(active: Boolean, snapshot: ServerSnapshot?): View {
        val container = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val headerRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(UiTheme.dp(activity, 2), 0, 0, UiTheme.dp(activity, 6))
        }
        headerRow.addView(UiTheme.label(activity, "ATIVIDADE DO SERVIDOR SELECIONADO", 11, UiTheme.mint, bold = true))
        container.addView(headerRow)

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
        row2.addView(createMetric("ARQUIVOS NA PASTA", snapshot?.files?.toString() ?: "0"), LinearLayout.LayoutParams(0, -2, 1f))
        row2.addView(createMetric("TEMPO ATIVO", uptime), LinearLayout.LayoutParams(0, -2, 1f))
        statsCard.addView(row2)

        val row3 = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, UiTheme.dp(activity, 14), 0, 0)
        }
        row3.addView(createMetric("DADOS RECEBIDOS", FormatUtils.formatBytes(snapshot?.bytesReceived ?: 0)), LinearLayout.LayoutParams(0, -2, 1f))
        row3.addView(createMetric("DADOS ENVIADOS", FormatUtils.formatBytes(snapshot?.bytesSent ?: 0)), LinearLayout.LayoutParams(0, -2, 1f))
        statsCard.addView(row3)

        clusterTotalsBanner = UiTheme.label(activity, "", 11, UiTheme.skyBlue, bold = true).apply {
            setPadding(0, UiTheme.dp(activity, 12), 0, 0)
        }
        statsCard.addView(clusterTotalsBanner)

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
            headerRow.addView(View(activity), LinearLayout.LayoutParams(0, 1, 1f))

            val copyLogBtn = UiTheme.label(activity, "Copiar Tudo", 11, UiTheme.mint, bold = true).apply {
                isClickable = true
                isFocusable = true
                setPadding(UiTheme.dp(activity, 8), UiTheme.dp(activity, 4), UiTheme.dp(activity, 4), UiTheme.dp(activity, 4))
                setOnClickListener {
                    val source = if (activeFilter == "CLUSTER") lastClusterEvents else lastSelectedEvents
                    val logs = source.joinToString("\n")
                    if (logs.isNotEmpty()) {
                        copyToClipboard("Logs AndServer", logs)
                    } else {
                        Toast.makeText(activity, "Nenhum log para copiar", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            headerRow.addView(copyLogBtn)
            addView(headerRow)

            val filterRow = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, UiTheme.dp(activity, 8), 0, UiTheme.dp(activity, 8))
            }
            val filters = listOf(
                "SELECTED" to "Selecionado",
                "CLUSTER" to "Todos Servidores",
                "ERRORS" to "Erros",
                "FILES" to "Tráfego"
            )
            filters.forEach { (key, label) ->
                val btn = Button(activity).apply {
                    text = label
                    textSize = 10f
                    isAllCaps = false
                    typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                    setOnClickListener {
                        activeFilter = key
                        updateFilterButtonStyles()
                        refreshLogsView()
                    }
                }
                filterButtons[key] = btn
                filterRow.addView(btn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, UiTheme.dp(activity, 28)).apply {
                    rightMargin = UiTheme.dp(activity, 6)
                })
            }
            updateFilterButtonStyles()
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

    private fun updateFilterButtonStyles() {
        filterButtons.forEach { (key, btn) ->
            val selected = activeFilter == key
            btn.setTextColor(if (selected) Color.WHITE else UiTheme.textSubtle)
            btn.background = UiTheme.roundedDrawable(
                activity,
                if (selected) UiTheme.mintDark else UiTheme.glassInnerBg,
                if (selected) UiTheme.mint else UiTheme.glassInnerBorder,
                UiTheme.dp(activity, 1),
                UiTheme.dp(activity, 10).toFloat()
            )
        }
    }

    private fun refreshLogsView() {
        val base = if (activeFilter == "CLUSTER") lastClusterEvents else lastSelectedEvents
        val filtered = when (activeFilter) {
            "ERRORS" -> lastClusterEvents.filter {
                it.contains("404") || it.contains("500") || it.contains("401") || it.contains("403") ||
                    it.contains("429") || it.contains("530") || it.contains("bloqueado") || it.contains("Falha")
            }
            "FILES" -> base.filter {
                it.contains("/files/") || it.contains("Upload") || it.contains("Download") ||
                    it.contains("FTP") || it.contains("DAV") || it.contains("PROXY") || it.contains("CONNECT")
            }
            else -> base
        }
        dashboardLog?.text = if (filtered.isEmpty()) {
            "Nenhum evento registrado para o filtro atual."
        } else {
            filtered.take(12).joinToString("\n\n")
        }
    }

    fun update(cluster: ClusterSnapshot, selectedServerId: String, isTablet: Boolean) {
        val selected = cluster.instances.firstOrNull { it.id == selectedServerId } ?: cluster.instances.firstOrNull()
        currentSelectedSnapshot = selected

        // Atualiza cabeçalho do Cluster Multi-Servidor
        clusterStatusBadgeBox?.removeAllViews()
        clusterStatusBadgeBox?.addView(
            UiTheme.liquidBadge(
                activity,
                "${cluster.activeCount} / ${cluster.totalCount} ONLINE",
                if (cluster.activeCount > 0) UiTheme.mint else UiTheme.amber,
                if (cluster.activeCount > 0) UiTheme.mintDark else UiTheme.amberDark
            )
        )
        clusterSummarySubtitle?.text = if (cluster.activeCount > 0) {
            val activePorts = cluster.instances.filter { it.running }.joinToString(", ") { "${it.scheme.uppercase()} :${it.port}" }
            "Em execução: $activePorts"
        } else {
            "${cluster.totalCount} servidor(es) configurado(s) · Todos parados"
        }

        // Reconstrói lista de instâncias apenas se houve mudança estrutural/estado
        val sig = "$selectedServerId|" + cluster.instances.joinToString(";") {
            "${it.id}:${it.running}:${it.port}:${it.name}:${it.type}:${it.networkScope}:${it.subFolder}"
        }
        if (sig != lastRosterSignature) {
            lastRosterSignature = sig
            populateServerRows(cluster.instances, selected?.id ?: selectedServerId)
        }

        val port = selected?.port ?: ServerService.DEFAULT_TLS_PORT
        val active = selected?.running == true
        val isInternet = selected?.networkScope == "internet"
        val scheme = selected?.scheme ?: "https"
        val profile = ServerProfiles.get(selected?.type ?: "web")

        statusBadgeContainer?.removeAllViews()
        statusBadgeContainer?.addView(
            UiTheme.liquidBadge(
                activity,
                if (active) "ONLINE" else "PARADO",
                if (active) UiTheme.mint else UiTheme.amber,
                if (active) UiTheme.mintDark else UiTheme.amberDark
            )
        )

        scopeBadgeContainer?.removeAllViews()
        scopeBadgeContainer?.addView(
            UiTheme.liquidBadge(
                activity,
                if (isInternet) "WAN / PÚBLICO" else "REDE LOCAL",
                if (isInternet) UiTheme.skyBlue else UiTheme.mint,
                if (isInternet) UiTheme.skyBlueDark else UiTheme.mintDark
            )
        )

        powerBadgeContainer?.removeAllViews()
        if (cluster.powerProfile.isNotEmpty()) {
            powerBadgeContainer?.addView(
                UiTheme.liquidBadge(
                    activity,
                    if (cluster.batteryTemp > 0) "%.1f°C".format(cluster.batteryTemp) else "⚡ SMART",
                    UiTheme.violet,
                    UiTheme.violetDark
                )
            )
        }

        protocolChip?.text = when (scheme) {
            "ftp" -> "📡 FTP RFC 959"
            "http" -> "🔀 HTTP / TCP"
            else -> "🔒 TLS 1.3"
        }

        dashboardTitle?.text = "${profile.icon} ${selected?.name ?: profile.shortName} · ${if (active) "Porta $port" else "Parado (Porta $port)"}"
        dashboardSubtitle?.text = profile.description

        val lanIp = FormatUtils.getLanAddress()
        val lanUrl = "$scheme://$lanIp:$port"
        dashboardAddressLan?.apply {
            text = if (active) lanUrl else "$lanUrl  (offline)"
            tag = if (active) lanUrl else ""
        }

        wanAddressBox?.visibility = if (isInternet) View.VISIBLE else View.GONE
        if (isInternet) {
            val publicIp = selected.publicIp
            val wanUrl = if (active && !publicIp.isNullOrEmpty()) "$scheme://$publicIp:$port" else null
            dashboardAddressWan?.apply {
                text = when {
                    active && wanUrl != null -> wanUrl
                    active && publicIp == null -> "Detectando IP público externo..."
                    else -> "Inicie este servidor para expor à internet."
                }
                tag = wanUrl
            }
        }

        dashboardBrowseBtn?.text = if (scheme == "ftp") "📋 COPIAR" else "🌐 ABRIR"

        dashboardAction?.apply {
            text = if (active) "PARAR ESTE SERVIDOR" else "INICIAR ESTE SERVIDOR"
            setTextColor(Color.WHITE)
            background = if (active) {
                UiTheme.roundedDrawable(activity, UiTheme.rose, 0, 0, UiTheme.dp(activity, 14).toFloat())
            } else {
                GradientDrawable(
                    GradientDrawable.Orientation.LEFT_RIGHT,
                    intArrayOf(UiTheme.mint, UiTheme.skyBlue)
                ).apply {
                    cornerRadius = UiTheme.dp(activity, 14).toFloat()
                }
            }
        }

        if (cluster.ramTotalBytes > 0) {
            val ramPercent = ((cluster.ramUsedBytes * 100) / cluster.ramTotalBytes).toInt()
            ramLabel?.text = "RAM: ${FormatUtils.formatBytes(cluster.ramUsedBytes)} usados de ${FormatUtils.formatBytes(cluster.ramTotalBytes)} ($ramPercent%)"
            ramBarContainer?.removeAllViews()
            ramBarContainer?.addView(
                UiTheme.liquidProgressBar(
                    activity,
                    ramPercent,
                    if (ramPercent > 85) UiTheme.rose else if (ramPercent > 70) UiTheme.amber else UiTheme.violet
                )
            )
        }

        val sTotal = selected?.storageTotalBytes?.takeIf { it > 0 } ?: cluster.storageTotalBytes
        val sFree = if ((selected?.storageTotalBytes ?: 0) > 0) selected!!.storageFreeBytes else cluster.storageFreeBytes
        if (sTotal > 0) {
            val sUsed = sTotal - sFree
            val sPercent = ((sUsed * 100) / sTotal).toInt()
            storageLabel?.text = "Armazenamento: ${FormatUtils.formatBytes(sFree)} livres de ${FormatUtils.formatBytes(sTotal)}"
            storageBarContainer?.removeAllViews()
            storageBarContainer?.addView(
                UiTheme.liquidProgressBar(
                    activity,
                    sPercent,
                    if (sPercent > 90) UiTheme.rose else UiTheme.skyBlue
                )
            )
        }

        shieldLabel?.text = if (cluster.totalBlockedIps > 0) "⚠️ ${cluster.totalBlockedIps} IPs banidos" else "🛡️ Escudo Ativo (0 Bans)"
        shieldLabel?.setTextColor(if (cluster.totalBlockedIps > 0) UiTheme.amber else UiTheme.mint)

        metricViews["REQUISIÇÕES"]?.text = selected?.requests?.toString() ?: "0"
        metricViews["CONEXÕES ATIVAS"]?.text = selected?.clients?.toString() ?: "0"
        metricViews["ARQUIVOS NA PASTA"]?.text = selected?.files?.toString() ?: "0"
        metricViews["TEMPO ATIVO"]?.text = if (active) FormatUtils.formatDuration(System.currentTimeMillis() - selected.startedAt) else "—"
        metricViews["DADOS RECEBIDOS"]?.text = FormatUtils.formatBytes(selected?.bytesReceived ?: 0)
        metricViews["DADOS ENVIADOS"]?.text = FormatUtils.formatBytes(selected?.bytesSent ?: 0)

        clusterTotalsBanner?.text = "Σ Total no Dispositivo (${cluster.activeCount}/${cluster.totalCount} ativos): " +
            "${cluster.totalRequests} reqs · ${cluster.totalClients} clientes · ↑ ${FormatUtils.formatBytes(cluster.totalBytesSent)} · ↓ ${FormatUtils.formatBytes(cluster.totalBytesReceived)}"

        lastSelectedEvents = selected?.recentEvents.orEmpty()
        lastClusterEvents = cluster.instances.flatMap { it.recentEvents }.sortedDescending()
        refreshLogsView()

        val storageLoc = if (selected?.storageLocation == "external") "Cartão SD / Externo" else "Interno"
        val folderInfo = if (selected?.subFolder.isNullOrEmpty()) "/hosted (Raiz)" else "/hosted/${selected.subFolder}"
        dashboardProfile?.text = "Instância: ${selected?.name ?: "—"}\nTipo: ${profile.name}\nModo: ${if (isInternet) "Toda a Internet (WAN)" else "Rede Local (LAN)"}\nDiretório: $folderInfo ($storageLoc)\nProtocolo: ${scheme.uppercase()} na porta $port"
    }

    private fun showQrDialog(url: String, snap: ServerSnapshot) {
        val dialog = Dialog(activity)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val view = UiTheme.glassCard(activity, 24).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            val pad = UiTheme.dp(activity, 20)
            setPadding(pad, pad, pad, pad)
        }

        val profile = ServerProfiles.get(snap.type)
        view.addView(UiTheme.label(activity, "${profile.icon} ${snap.name}", 18, UiTheme.textPrimary, bold = true))
        view.addView(UiTheme.label(activity, "Aponte a câmera ou utilize o comando rápido para ${profile.shortName}:", 13, UiTheme.textMuted).apply {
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

        val (helperTitle, helperCmd) = when (snap.type) {
            "ftp" -> "CONECTAR VIA FTP (EXPLORER / FILEZILLA / CLI):" to url
            "drive" -> "MONTAR UNIDADE WEBDAV (WINDOWS / MAC):" to "net use Z: $url/webdav"
            "streaming" -> "PLAYLIST M3U (VLC / KODI / SMART TV):" to "$url/stream/playlist.m3u"
            "proxy" -> "SCRIPT AUTOMÁTICO DE PROXY (PAC URL):" to "$url/proxy.pac"
            "webhook" -> "ENVIAR WEBHOOK DE TESTE (CURL):" to "curl -k -X POST $url/hook/teste -d '{\"ok\":true}'"
            "monitor" -> "ENDPOINT PROMETHEUS METRICS:" to "$url/metrics"
            else -> "ACESSO DIRETO (TOQUE PARA COPIAR):" to url
        }

        val cmdBox = UiTheme.glassInner(activity, 12).apply {
            addView(UiTheme.label(activity, helperTitle, 9, UiTheme.skyBlue, bold = true))
            val cmdTxt = TextView(activity).apply {
                text = helperCmd
                textSize = 11f
                typeface = Typeface.MONOSPACE
                setTextColor(Color.WHITE)
                setPadding(0, UiTheme.dp(activity, 4), 0, 0)
                isClickable = true
                setOnClickListener { copyToClipboard("Comando", helperCmd) }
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
                putExtra(Intent.EXTRA_SUBJECT, "Servidor AndServer · ${snap.name}")
                putExtra(Intent.EXTRA_TEXT, "Acesse ${snap.name} (${profile.shortName}): $url")
            }
            activity.startActivity(Intent.createChooser(shareIntent, "Compartilhar Servidor"))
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
        Toast.makeText(activity, "$label copiado!", Toast.LENGTH_SHORT).show()
    }
}
