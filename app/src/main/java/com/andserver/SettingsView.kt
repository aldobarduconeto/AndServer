package com.andserver

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.StatFs
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.Spinner
import android.widget.Switch
import android.widget.Toast
import java.io.File

/**
 * Tela de Ajustes Globais, Hardware e Criação Rápida de Instâncias com design Liquid Glass.
 */
class SettingsView(
    private val activity: Activity,
    private val onRestartActiveServers: () -> Unit,
    private val onRefreshScreen: () -> Unit,
    private val onQuickProvisionType: (String) -> Unit
) {

    fun render(
        container: LinearLayout,
        isTablet: Boolean,
        totalServersCount: Int,
        activeServersCount: Int
    ) {
        container.addView(UiTheme.label(activity, "AJUSTES GLOBAIS, HARDWARE E RECURSOS", 11, UiTheme.mint, bold = true).apply {
            setPadding(UiTheme.dp(activity, 2), 0, 0, UiTheme.dp(activity, 4))
        })
        container.addView(UiTheme.label(
            activity,
            "Gerencie limites globais de banda, energia, auto-boot e adicione novos tipos de servidores em 1 toque.",
            13,
            UiTheme.textMuted
        ).apply {
            setPadding(UiTheme.dp(activity, 2), 0, 0, UiTheme.dp(activity, 14))
        })

        container.addView(buildQuickMultiServerTemplatesCard())
        container.addView(buildHardwarePowerCard(), UiTheme.marginTop(activity, 12))

        val content = if (isTablet) {
            val cols = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
            val leftCol = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            val rightCol = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }

            leftCol.addView(buildStoragePartitionCard())
            leftCol.addView(buildSpeedLimitCard(), UiTheme.marginTop(activity, 12))
            leftCol.addView(buildDriveCard(), UiTheme.marginTop(activity, 12))
            leftCol.addView(buildWorkerCard(), UiTheme.marginTop(activity, 12))
            leftCol.addView(buildScreenCard(), UiTheme.marginTop(activity, 12))

            rightCol.addView(buildBootAutoStartCard())
            rightCol.addView(buildSecurityShieldCard(), UiTheme.marginTop(activity, 12))
            rightCol.addView(buildStreamingCard(), UiTheme.marginTop(activity, 12))
            rightCol.addView(buildSiteManagerCard(), UiTheme.marginTop(activity, 12))
            rightCol.addView(buildStorageCard(), UiTheme.marginTop(activity, 12))

            cols.addView(leftCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            cols.addView(View(activity), LinearLayout.LayoutParams(UiTheme.dp(activity, 18), 1))
            cols.addView(rightCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            cols
        } else {
            val stack = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            stack.addView(buildStoragePartitionCard())
            stack.addView(buildSpeedLimitCard(), UiTheme.marginTop(activity, 12))
            stack.addView(buildBootAutoStartCard(), UiTheme.marginTop(activity, 12))
            stack.addView(buildSecurityShieldCard(), UiTheme.marginTop(activity, 12))
            stack.addView(buildDriveCard(), UiTheme.marginTop(activity, 12))
            stack.addView(buildStreamingCard(), UiTheme.marginTop(activity, 12))
            stack.addView(buildSiteManagerCard(), UiTheme.marginTop(activity, 12))
            stack.addView(buildWorkerCard(), UiTheme.marginTop(activity, 12))
            stack.addView(buildScreenCard(), UiTheme.marginTop(activity, 12))
            stack.addView(buildStorageCard(), UiTheme.marginTop(activity, 12))
            stack
        }
        container.addView(content, UiTheme.marginTop(activity, 12))

        val footer = UiTheme.label(
            activity,
            "AndServer Multi-Node · $totalServersCount servidor(es) cadastrado(s) ($activeServersCount online) · ${ServerProfiles.ALL.size} tipos disponíveis",
            12,
            UiTheme.textSubtle
        ).apply {
            setPadding(UiTheme.dp(activity, 4), UiTheme.dp(activity, 20), UiTheme.dp(activity, 4), 0)
            gravity = Gravity.CENTER_HORIZONTAL
        }
        container.addView(footer)
    }

    /**
     * Provisionamento em 1 toque de novos tipos de servidores em portas livres paralelas.
     */
    private fun buildQuickMultiServerTemplatesCard(): View = UiTheme.glassCard(activity, 18).apply {
        addView(UiTheme.label(activity, "🖧 LANÇAMENTO RÁPIDO DE NOVOS SERVIDORES PARALELOS", 12, UiTheme.mint, bold = true))
        addView(UiTheme.label(
            activity,
            "Adicione e inicie instantaneamente um novo servidor especializado em uma porta livre sem interromper os demais:",
            12,
            UiTheme.textMuted
        ).apply {
            setPadding(0, UiTheme.dp(activity, 4), 0, UiTheme.dp(activity, 10))
        })

        val quickTypes = listOf(
            "ftp" to "📡 + FTP Nativo",
            "gallery" to "🖼️ + Galeria Fotos",
            "dropzone" to "📥 + Caixa Coleta",
            "clipboard" to "📋 + Clipboard",
            "chat" to "💬 + Chat LAN",
            "webhook" to "🪝 + Webhook/Mock",
            "proxy" to "🔀 + Proxy HTTP",
            "monitor" to "📊 + Monitor IoT"
        )

        quickTypes.chunked(2).forEachIndexed { rowIndex, pair ->
            val row = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
            pair.forEachIndexed { colIndex, (typeId, label) ->
                val btn = UiTheme.glassButton(activity, label, isPrimary = false) {
                    onQuickProvisionType(typeId)
                }.apply {
                    textSize = 11.5f
                }
                row.addView(btn, LinearLayout.LayoutParams(0, UiTheme.dp(activity, 40), 1f).apply {
                    if (colIndex > 0) leftMargin = UiTheme.dp(activity, 8)
                })
            }
            addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                if (rowIndex > 0) topMargin = UiTheme.dp(activity, 8)
            })
        }
    }

    private fun buildHardwarePowerCard(): View = UiTheme.glassCard(activity, 18).apply {
        val power = DevicePowerManager(activity)
        addView(UiTheme.label(activity, "⚡ HARDWARE & EFICIÊNCIA ENERGÉTICA", 12, UiTheme.skyBlue, bold = true))
        val profileDesc = power.getPowerProfileLabel()
        val cores = power.cpuCores
        val memoryMb = Runtime.getRuntime().maxMemory() / (1024 * 1024)
        addView(UiTheme.label(
            activity,
            "• Processador: $cores núcleos compartilhados entre múltiplos servidores\n• Memória Heap: Até ${memoryMb} MB com BufferPool reutilizável de 128 KB\n• Energia & Bateria: $profileDesc\n• Compressão GZIP & mDNS: Ativos por instância\n• Otimização Doze: Wi-Fi lock sob demanda apenas durante transferências",
            12,
            UiTheme.textMuted
        ).apply {
            setPadding(0, UiTheme.dp(activity, 6), 0, UiTheme.dp(activity, 4))
            setLineSpacing(UiTheme.dp(activity, 4).toFloat(), 1f)
        })
    }

    private fun buildSpeedLimitCard(): View = UiTheme.glassCard(activity, 18).apply {
        val prefs = activity.getSharedPreferences("andserver", Context.MODE_PRIVATE)
        addView(UiTheme.label(activity, "🚀 LIMITE DE VELOCIDADE & BANDA (THROTTLING)", 12, UiTheme.mint, bold = true))
        addView(UiTheme.label(activity, "Evite sobrecarregar o Wi-Fi limitando a taxa máxima de download e upload dos servidores.", 12, UiTheme.textMuted).apply {
            setPadding(0, UiTheme.dp(activity, 4), 0, UiTheme.dp(activity, 10))
        })

        val limits = listOf(
            0L to "Ilimitado (Velocidade Máxima)",
            2L * 1024 * 1024 to "2 MB/s (Econômico)",
            5L * 1024 * 1024 to "5 MB/s (Recomendado p/ Mídia)",
            10L * 1024 * 1024 to "10 MB/s (Streaming HD)",
            25L * 1024 * 1024 to "25 MB/s (Alta Performance)"
        )
        val spinner = Spinner(activity).apply {
            background = UiTheme.roundedDrawable(activity, UiTheme.glassInnerBg, UiTheme.glassInnerBorder, UiTheme.dp(activity, 1), UiTheme.dp(activity, 10).toFloat())
            setPadding(UiTheme.dp(activity, 10), UiTheme.dp(activity, 8), UiTheme.dp(activity, 10), UiTheme.dp(activity, 8))
        }
        spinner.adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_dropdown_item, limits.map { it.second })

        val currentLimit = prefs.getLong("speed_limit", 0L)
        val selectedIdx = limits.indexOfFirst { it.first == currentLimit }.coerceAtLeast(0)
        spinner.setSelection(selectedIdx)

        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val newLimit = limits[position].first
                if (prefs.getLong("speed_limit", 0L) != newLimit) {
                    prefs.edit().putLong("speed_limit", newLimit).apply()
                    val updated = ServerRepository.loadAll(activity).map { it.copy(speedLimitBytesPerSec = newLimit) }
                    ServerRepository.saveAll(activity, updated)
                    Toast.makeText(activity, "Limite atualizado: ${limits[position].second}", Toast.LENGTH_SHORT).show()
                    onRestartActiveServers()
                }
            }
        }
        addView(spinner)
    }

    private fun buildBootAutoStartCard(): View = UiTheme.glassCard(activity, 18).apply {
        val prefs = activity.getSharedPreferences("andserver", Context.MODE_PRIVATE)
        addView(UiTheme.label(activity, "⚡ INICIALIZAÇÃO COM O APARELHO (BOOT)", 12, UiTheme.skyBlue, bold = true))
        addView(UiTheme.label(activity, "Inicia automaticamente todos os servidores marcados para Auto-Boot ao ligar o dispositivo.", 12, UiTheme.textMuted).apply {
            setPadding(0, UiTheme.dp(activity, 4), 0, UiTheme.dp(activity, 8))
        })
        val switch = Switch(activity).apply {
            text = "Auto-iniciar servidores no boot"
            setTextColor(UiTheme.textPrimary)
            isChecked = prefs.getBoolean("autostart_on_boot", false)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean("autostart_on_boot", checked).apply()
                Toast.makeText(activity, if (checked) "Auto-boot ativado!" else "Auto-boot desativado.", Toast.LENGTH_SHORT).show()
            }
        }
        addView(switch)
    }

    private fun buildSecurityShieldCard(): View = UiTheme.glassCard(activity, 18).apply {
        addView(UiTheme.label(activity, "🛡️ ESCUDO ANTI-FORÇA BRUTA GLOBAL", 12, UiTheme.violet, bold = true))
        addView(UiTheme.label(activity, "Protege todas as instâncias (HTTPS, HTTP, Proxy e FTP) contra tentativas repetidas de senha incorreta.", 12, UiTheme.textMuted).apply {
            setPadding(0, UiTheme.dp(activity, 4), 0, UiTheme.dp(activity, 10))
        })

        val unbanBtn = UiTheme.glassButton(activity, "DESBLOQUEAR IPS EM TODOS OS SERVIDORES", isPrimary = false) {
            (activity as? MainActivity)?.clearBlockedIps()
            Toast.makeText(activity, "Lista de IPs banidos zerada em todos os servidores!", Toast.LENGTH_SHORT).show()
            onRefreshScreen()
        }
        addView(unbanBtn)
    }

    private fun buildStoragePartitionCard(): View = UiTheme.glassCard(activity, 18).apply {
        val prefs = activity.getSharedPreferences("andserver", Context.MODE_PRIVATE)
        val currentLoc = prefs.getString("storage_location", "internal") ?: "internal"

        addView(UiTheme.label(activity, "💽 ARMAZENAMENTO PADRÃO", 12, UiTheme.mint, bold = true))
        addView(UiTheme.label(activity, "Define o armazenamento padrão para novos servidores (você também pode escolher individualmente por servidor).", 12, UiTheme.textMuted).apply {
            setPadding(0, UiTheme.dp(activity, 4), 0, UiTheme.dp(activity, 10))
        })

        val internalStat = try { StatFs(activity.filesDir.path) } catch (_: Exception) { null }
        val internalFree = internalStat?.availableBytes ?: 0L
        val internalTotal = internalStat?.totalBytes ?: 0L

        val extDir = activity.getExternalFilesDir(null)
        val externalStat = try { extDir?.let { StatFs(it.path) } } catch (_: Exception) { null }
        val externalFree = externalStat?.availableBytes ?: 0L
        val externalTotal = externalStat?.totalBytes ?: 0L

        val internalRadio = RadioButton(activity).apply {
            text = "Armazenamento Interno (${FormatUtils.formatBytes(internalFree)} livres de ${FormatUtils.formatBytes(internalTotal)})"
            setTextColor(UiTheme.textPrimary)
            isChecked = currentLoc == "internal"
            background = UiTheme.roundedDrawable(activity, UiTheme.glassInnerBg, if (isChecked) UiTheme.mint else UiTheme.glassInnerBorder, UiTheme.dp(activity, 1), UiTheme.dp(activity, 10).toFloat())
            setPadding(UiTheme.dp(activity, 12), UiTheme.dp(activity, 10), UiTheme.dp(activity, 12), UiTheme.dp(activity, 10))
        }

        val externalRadio = RadioButton(activity).apply {
            text = "Cartão SD / Armazenamento Externo (${FormatUtils.formatBytes(externalFree)} livres de ${FormatUtils.formatBytes(externalTotal)})"
            setTextColor(UiTheme.textPrimary)
            isChecked = currentLoc == "external"
            background = UiTheme.roundedDrawable(activity, UiTheme.glassInnerBg, if (isChecked) UiTheme.skyBlue else UiTheme.glassInnerBorder, UiTheme.dp(activity, 1), UiTheme.dp(activity, 10).toFloat())
            setPadding(UiTheme.dp(activity, 12), UiTheme.dp(activity, 10), UiTheme.dp(activity, 12), UiTheme.dp(activity, 10))
        }

        internalRadio.setOnClickListener {
            prefs.edit().putString("storage_location", "internal").apply()
            internalRadio.isChecked = true
            externalRadio.isChecked = false
            internalRadio.background = UiTheme.roundedDrawable(activity, UiTheme.glassInnerBg, UiTheme.mint, UiTheme.dp(activity, 1), UiTheme.dp(activity, 10).toFloat())
            externalRadio.background = UiTheme.roundedDrawable(activity, UiTheme.glassInnerBg, UiTheme.glassInnerBorder, UiTheme.dp(activity, 1), UiTheme.dp(activity, 10).toFloat())
            Toast.makeText(activity, "Padrão alterado para Armazenamento Interno!", Toast.LENGTH_SHORT).show()
        }

        externalRadio.setOnClickListener {
            prefs.edit().putString("storage_location", "external").apply()
            externalRadio.isChecked = true
            internalRadio.isChecked = false
            externalRadio.background = UiTheme.roundedDrawable(activity, UiTheme.glassInnerBg, UiTheme.skyBlue, UiTheme.dp(activity, 1), UiTheme.dp(activity, 10).toFloat())
            internalRadio.background = UiTheme.roundedDrawable(activity, UiTheme.glassInnerBg, UiTheme.glassInnerBorder, UiTheme.dp(activity, 1), UiTheme.dp(activity, 10).toFloat())
            Toast.makeText(activity, "Padrão alterado para Cartão SD / Externo!", Toast.LENGTH_SHORT).show()
        }

        addView(internalRadio)
        addView(externalRadio, UiTheme.marginTop(activity, 8))
    }

    private fun buildWorkerCard(): View = UiTheme.glassCard(activity, 18).apply {
        val prefs = activity.getSharedPreferences("andserver", Context.MODE_PRIVATE)
        val power = DevicePowerManager(activity)
        addView(UiTheme.label(activity, "CONEXÕES SIMULTÂNEAS POR SERVIDOR (WORKERS)", 12, UiTheme.textPrimary, bold = true))
        addView(UiTheme.label(activity, "Gerencia o pool de threads elástico por instância ativa.", 12, UiTheme.textMuted).apply {
            setPadding(0, UiTheme.dp(activity, 4), 0, UiTheme.dp(activity, 10))
        })
        val spinner = Spinner(activity).apply {
            background = UiTheme.roundedDrawable(activity, UiTheme.glassInnerBg, UiTheme.glassInnerBorder, UiTheme.dp(activity, 1), UiTheme.dp(activity, 10).toFloat())
            setPadding(UiTheme.dp(activity, 10), UiTheme.dp(activity, 8), UiTheme.dp(activity, 10), UiTheme.dp(activity, 8))
        }
        val options = listOf(power.cpuCores, 2, 4, 8, 12, 16, 24, 32).distinct().sorted()
        spinner.adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_dropdown_item, options.map {
            if (it == power.cpuCores) "$it conexões (Ideal para ${power.cpuCores} núcleos)" else "$it conexões simultâneas"
        })
        spinner.setSelection(options.indexOf(prefs.getInt("workers", power.cpuCores)).coerceAtLeast(0))
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val chosen = options[position]
                val changed = prefs.getInt("workers", power.cpuCores) != chosen
                if (changed) {
                    prefs.edit().putInt("workers", chosen).apply()
                    val updated = ServerRepository.loadAll(activity).map { it.copy(workers = chosen) }
                    ServerRepository.saveAll(activity, updated)
                    onRestartActiveServers()
                }
            }
        }
        addView(spinner)
    }

    private fun buildScreenCard(): View = UiTheme.glassCard(activity, 18).apply {
        val prefs = activity.getSharedPreferences("andserver", Context.MODE_PRIVATE)
        addView(UiTheme.label(activity, "MANTER TELA LIGADA", 12, UiTheme.textPrimary, bold = true))
        addView(UiTheme.label(activity, "Impede suspensão de rede durante transferências longas.", 12, UiTheme.textMuted).apply {
            setPadding(0, UiTheme.dp(activity, 4), 0, UiTheme.dp(activity, 8))
        })
        val switch = Switch(activity).apply {
            text = "Evitar modo de repouso"
            setTextColor(UiTheme.textPrimary)
            isChecked = prefs.getBoolean("keep_screen", false)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean("keep_screen", checked).apply()
                if (checked) {
                    activity.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    activity.window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }
        }
        addView(switch)
    }

    private fun buildSiteManagerCard(): View = UiTheme.glassCard(activity, 18).apply {
        val prefs = activity.getSharedPreferences("andserver", Context.MODE_PRIVATE)
        val loc = prefs.getString("storage_location", "internal") ?: "internal"
        val baseDir = if (loc == "external") (activity.getExternalFilesDir(null) ?: activity.filesDir) else activity.filesDir
        val hostedDir = File(baseDir, "hosted")
        val wwwDir = File(hostedDir, "www")
        val fileCount = if (wwwDir.exists()) wwwDir.walkTopDown().count { it.isFile } else 0

        addView(UiTheme.label(activity, "🚀 SITE WEB HOSPEDADO (PASTA WWW)", 12, UiTheme.mint, bold = true))
        addView(UiTheme.label(activity, "Hospede sites estáticos ou SPAs (/hosted/www). Atualmente $fileCount arquivo(s) no template.", 12, UiTheme.textMuted).apply {
            setPadding(0, UiTheme.dp(activity, 4), 0, UiTheme.dp(activity, 12))
        })

        val btnRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        val resetSiteBtn = UiTheme.glassButton(activity, "RESTAURAR SITE", isPrimary = false) {
            SiteTemplateManager.createDefaultSiteFiles(hostedDir, overwrite = true)
            Toast.makeText(activity, "Site padrão restaurado em /hosted/www!", Toast.LENGTH_SHORT).show()
            onRefreshScreen()
        }
        btnRow.addView(resetSiteBtn, LinearLayout.LayoutParams(0, UiTheme.dp(activity, 42), 1f))

        val launchSiteBtn = UiTheme.glassButton(activity, "+ SERVIDOR SITE", isPrimary = false) {
            onQuickProvisionType("site")
        }
        btnRow.addView(launchSiteBtn, LinearLayout.LayoutParams(0, UiTheme.dp(activity, 42), 1f).apply {
            leftMargin = UiTheme.dp(activity, 8)
        })
        addView(btnRow)
    }

    private fun buildDriveCard(): View = UiTheme.glassCard(activity, 18).apply {
        addView(UiTheme.label(activity, "💾 DRIVE NA REDE LOCAL (WEBDAV)", 12, UiTheme.mint, bold = true))
        addView(UiTheme.label(activity, "Mapeie como unidade de disco (Z:\\) no Windows Explorer, Finder ou Linux.", 12, UiTheme.textMuted).apply {
            setPadding(0, UiTheme.dp(activity, 4), 0, UiTheme.dp(activity, 12))
        })

        val btnRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        val copyWebdavBtn = UiTheme.glassButton(activity, "COPIAR URL WEBDAV", isPrimary = false) {
            val lan = FormatUtils.getLanAddress()
            val driveSrv = ServerRepository.loadAll(activity).firstOrNull { it.type == "drive" }
                ?: ServerRepository.loadAll(activity).first()
            val scheme = if (driveSrv.useTls) "https" else "http"
            val url = "$scheme://$lan:${driveSrv.port}/webdav"
            val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("URL WebDAV", url))
            Toast.makeText(activity, "URL WebDAV copiada:\n$url", Toast.LENGTH_LONG).show()
        }
        btnRow.addView(copyWebdavBtn, LinearLayout.LayoutParams(0, UiTheme.dp(activity, 42), 1f))

        val useDriveBtn = UiTheme.glassButton(activity, "+ SERVIDOR DRIVE", isPrimary = false) {
            onQuickProvisionType("drive")
        }
        btnRow.addView(useDriveBtn, LinearLayout.LayoutParams(0, UiTheme.dp(activity, 42), 1f).apply {
            leftMargin = UiTheme.dp(activity, 8)
        })
        addView(btnRow)
    }

    private fun buildStreamingCard(): View = UiTheme.glassCard(activity, 18).apply {
        addView(UiTheme.label(activity, "🎬 STREAMING DE MÍDIA & SMART TV (M3U)", 12, UiTheme.skyBlue, bold = true))
        addView(UiTheme.label(activity, "Transmita vídeos e músicas para Smart TVs, VLC e Kodi.", 12, UiTheme.textMuted).apply {
            setPadding(0, UiTheme.dp(activity, 4), 0, UiTheme.dp(activity, 12))
        })

        val btnRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        val copyM3uBtn = UiTheme.glassButton(activity, "COPIAR M3U", isPrimary = false) {
            val lan = FormatUtils.getLanAddress()
            val streamSrv = ServerRepository.loadAll(activity).firstOrNull { it.type == "streaming" }
                ?: ServerRepository.loadAll(activity).first()
            val scheme = if (streamSrv.useTls) "https" else "http"
            val url = "$scheme://$lan:${streamSrv.port}/stream/playlist.m3u"
            val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("URL Playlist M3U", url))
            Toast.makeText(activity, "URL M3U copiada:\n$url", Toast.LENGTH_LONG).show()
        }
        btnRow.addView(copyM3uBtn, LinearLayout.LayoutParams(0, UiTheme.dp(activity, 42), 1f))

        val useStreamBtn = UiTheme.glassButton(activity, "+ STREAMING", isPrimary = false) {
            onQuickProvisionType("streaming")
        }
        btnRow.addView(useStreamBtn, LinearLayout.LayoutParams(0, UiTheme.dp(activity, 42), 1f).apply {
            leftMargin = UiTheme.dp(activity, 8)
        })
        addView(btnRow)
    }

    private fun buildStorageCard(): View = UiTheme.glassCard(activity, 18).apply {
        val prefs = activity.getSharedPreferences("andserver", Context.MODE_PRIVATE)
        val loc = prefs.getString("storage_location", "internal") ?: "internal"
        val baseDir = if (loc == "external") (activity.getExternalFilesDir(null) ?: activity.filesDir) else activity.filesDir
        val hostedDir = File(baseDir, "hosted")

        addView(UiTheme.label(activity, "ARMAZENAMENTO DE ARQUIVOS", 12, UiTheme.textPrimary, bold = true))
        addView(UiTheme.label(activity, "Limpeza rápida da pasta raiz /hosted (${if (loc == "external") "Cartão SD / Externo" else "Interno"}).", 12, UiTheme.textMuted).apply {
            setPadding(0, UiTheme.dp(activity, 4), 0, UiTheme.dp(activity, 12))
        })
        val clearBtn = UiTheme.glassButton(activity, "LIMPAR ARQUIVOS HOSPEDADOS", isPrimary = false) {
            val count = hostedDir.listFiles()?.count { it.walkTopDown().count { child -> child.isFile } > 0 && it.deleteRecursively() } ?: 0
            Toast.makeText(activity, "$count item(ns) removido(s)", Toast.LENGTH_SHORT).show()
            onRefreshScreen()
        }
        addView(clearBtn)
    }
}
