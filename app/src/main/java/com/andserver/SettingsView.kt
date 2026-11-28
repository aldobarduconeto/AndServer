package com.andserver

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.os.StatFs
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.Spinner
import android.widget.Switch
import android.widget.Toast
import java.io.File

/**
 * Visualização e lógica da tela de Ajustes (Settings) com design Liquid Glass.
 * Gerenciamento de armazenamento (Interno vs SD), controle de banda (Speed Limiter),
 * inicialização no boot, concorrência, escudo anti-força bruta e perfis de rede.
 */
class SettingsView(
    private val activity: Activity,
    private val onRestartServer: (Boolean) -> Unit,
    private val onRefreshScreen: () -> Unit
) {

    fun render(
        container: LinearLayout,
        isTablet: Boolean,
        selectedType: String,
        selectedScope: String,
        onTypeChanged: (String) -> Unit
    ) {
        val prefs = activity.getSharedPreferences("andserver", Context.MODE_PRIVATE)

        container.addView(UiTheme.label(activity, "AJUSTES, HARDWARE E RECURSOS", 11, UiTheme.mint, bold = true).apply {
            setPadding(UiTheme.dp(activity, 2), 0, 0, UiTheme.dp(activity, 4))
        })
        container.addView(UiTheme.label(activity, "Configure velocidade de transferência, armazenamento, inicialização automática e concorrência com design Liquid Glass.", 13, UiTheme.textMuted).apply {
            setPadding(UiTheme.dp(activity, 2), 0, 0, UiTheme.dp(activity, 16))
        })

        // Cartão de Hardware & Eficiência Energética
        container.addView(buildHardwarePowerCard())

        val content = if (isTablet) {
            val cols = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
            val leftCol = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            val rightCol = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }

            leftCol.addView(buildStoragePartitionCard())
            leftCol.addView(buildSpeedLimitCard(), UiTheme.marginTop(activity, 12))
            leftCol.addView(buildDriveCard(onTypeChanged), UiTheme.marginTop(activity, 12))
            leftCol.addView(buildWorkerCard(), UiTheme.marginTop(activity, 12))
            leftCol.addView(buildScreenCard(), UiTheme.marginTop(activity, 12))

            rightCol.addView(buildBootAutoStartCard())
            rightCol.addView(buildSecurityShieldCard(), UiTheme.marginTop(activity, 12))
            rightCol.addView(buildStreamingCard(onTypeChanged), UiTheme.marginTop(activity, 12))
            rightCol.addView(buildSiteManagerCard(onTypeChanged), UiTheme.marginTop(activity, 12))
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
            stack.addView(buildDriveCard(onTypeChanged), UiTheme.marginTop(activity, 12))
            stack.addView(buildStreamingCard(onTypeChanged), UiTheme.marginTop(activity, 12))
            stack.addView(buildSiteManagerCard(onTypeChanged), UiTheme.marginTop(activity, 12))
            stack.addView(buildWorkerCard(), UiTheme.marginTop(activity, 12))
            stack.addView(buildScreenCard(), UiTheme.marginTop(activity, 12))
            stack.addView(buildStorageCard(), UiTheme.marginTop(activity, 12))
            stack
        }
        container.addView(content, UiTheme.marginTop(activity, 14))

        val footer = UiTheme.label(
            activity,
            "AndServer · Perfil: ${ServerProfiles.nameOf(selectedType)} · Modo: ${if (selectedScope == "internet") "Internet (WAN)" else "Rede Local (LAN)"} · Porta ${prefs.getInt("port", ServerService.DEFAULT_TLS_PORT)}",
            12, UiTheme.textSubtle
        ).apply {
            setPadding(UiTheme.dp(activity, 4), UiTheme.dp(activity, 20), UiTheme.dp(activity, 4), 0)
            gravity = Gravity.CENTER_HORIZONTAL
        }
        container.addView(footer)
    }

    private fun buildHardwarePowerCard(): View = UiTheme.glassCard(activity, 18).apply {
        val power = DevicePowerManager(activity)
        addView(UiTheme.label(activity, "⚡ HARDWARE & EFICIÊNCIA ENERGÉTICA", 12, UiTheme.skyBlue, bold = true))
        val profileDesc = power.getPowerProfileLabel()
        val cores = power.cpuCores
        val memoryMb = Runtime.getRuntime().maxMemory() / (1024 * 1024)
        addView(UiTheme.label(
            activity,
            "• Processador: $cores núcleos de CPU disponíveis para processamento\n• Memória Heap: Até ${memoryMb} MB com buffers reutilizáveis de 64 KB (BufferPool)\n• Energia & Bateria: $profileDesc\n• Compressão GZIP: Ativa (reduz tráfego Wi-Fi em até 80%)\n• Otimização Doze: Wi-Fi lock ativado sob demanda, liberando repouso quando ocioso",
            12, UiTheme.textMuted
        ).apply {
            setPadding(0, UiTheme.dp(activity, 6), 0, UiTheme.dp(activity, 4))
            setLineSpacing(UiTheme.dp(activity, 4).toFloat(), 1f)
        })
    }

    /**
     * NOVO: Controle de Limite de Banda / Velocidade (Speed Limiter).
     */
    private fun buildSpeedLimitCard(): View = UiTheme.glassCard(activity, 18).apply {
        val prefs = activity.getSharedPreferences("andserver", Context.MODE_PRIVATE)
        addView(UiTheme.label(activity, "🚀 LIMITE DE VELOCIDADE & BANDA (THROTTLING)", 12, UiTheme.mint, bold = true))
        addView(UiTheme.label(activity, "Evite sobrecarregar o Wi-Fi residencial limitando a taxa máxima de download e upload.", 12, UiTheme.textMuted).apply {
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
                    Toast.makeText(activity, "Limite de velocidade atualizado: ${limits[position].second}", Toast.LENGTH_SHORT).show()
                    onRestartServer(false)
                }
            }
        }
        addView(spinner)
    }

    /**
     * NOVO: Inicialização Automática no Boot do Aparelho.
     */
    private fun buildBootAutoStartCard(): View = UiTheme.glassCard(activity, 18).apply {
        val prefs = activity.getSharedPreferences("andserver", Context.MODE_PRIVATE)
        addView(UiTheme.label(activity, "⚡ INICIALIZAÇÃO COM O APARELHO (BOOT)", 12, UiTheme.skyBlue, bold = true))
        addView(UiTheme.label(activity, "Inicia o serviço do servidor automaticamente sempre que o celular ou tablet for reiniciado.", 12, UiTheme.textMuted).apply {
            setPadding(0, UiTheme.dp(activity, 4), 0, UiTheme.dp(activity, 8))
        })
        val switch = Switch(activity).apply {
            text = "Auto-iniciar ao ligar o celular"
            setTextColor(UiTheme.textPrimary)
            isChecked = prefs.getBoolean("autostart_on_boot", false)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean("autostart_on_boot", checked).apply()
                Toast.makeText(activity, if (checked) "Auto-inicialização no boot ativada!" else "Auto-inicialização no boot desativada.", Toast.LENGTH_SHORT).show()
            }
        }
        addView(switch)
    }

    /**
     * NOVO: Escudo Anti-Força Bruta e Desbloqueio de IPs.
     */
    private fun buildSecurityShieldCard(): View = UiTheme.glassCard(activity, 18).apply {
        addView(UiTheme.label(activity, "🛡️ ESCUDO ANTI-FORÇA BRUTA (BRUTE-FORCE SHIELD)", 12, UiTheme.violet, bold = true))
        addView(UiTheme.label(activity, "Protege seu servidor contra ataques de dicionário e acessos não autorizados. Bloqueia automaticamente IPs após tentativas falhas consecutivas.", 12, UiTheme.textMuted).apply {
            setPadding(0, UiTheme.dp(activity, 4), 0, UiTheme.dp(activity, 10))
        })

        val unbanBtn = UiTheme.glassButton(activity, "DESBLOQUEAR TODOS OS IPS BANIDOS", isPrimary = false) {
            val mainAct = activity as? MainActivity
            mainAct?.clearBlockedIps()
            Toast.makeText(activity, "Lista de IPs bloqueados foi zerada com sucesso!", Toast.LENGTH_SHORT).show()
            onRefreshScreen()
        }
        addView(unbanBtn)
    }

    private fun buildStoragePartitionCard(): View = UiTheme.glassCard(activity, 18).apply {
        val prefs = activity.getSharedPreferences("andserver", Context.MODE_PRIVATE)
        val currentLoc = prefs.getString("storage_location", "internal") ?: "internal"

        addView(UiTheme.label(activity, "💽 CAPACIDADE & LOCAL DE ARMAZENAMENTO", 12, UiTheme.mint, bold = true))
        addView(UiTheme.label(activity, "Alterne entre armazenamento interno privado e armazenamento compartilhado/Cartão SD externo.", 12, UiTheme.textMuted).apply {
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
            Toast.makeText(activity, "Armazenamento Interno ativado!", Toast.LENGTH_SHORT).show()
            onRestartServer(false)
        }

        externalRadio.setOnClickListener {
            prefs.edit().putString("storage_location", "external").apply()
            externalRadio.isChecked = true
            internalRadio.isChecked = false
            externalRadio.background = UiTheme.roundedDrawable(activity, UiTheme.glassInnerBg, UiTheme.skyBlue, UiTheme.dp(activity, 1), UiTheme.dp(activity, 10).toFloat())
            internalRadio.background = UiTheme.roundedDrawable(activity, UiTheme.glassInnerBg, UiTheme.glassInnerBorder, UiTheme.dp(activity, 1), UiTheme.dp(activity, 10).toFloat())
            Toast.makeText(activity, "Armazenamento Externo / SD ativado!", Toast.LENGTH_SHORT).show()
            onRestartServer(false)
        }

        addView(internalRadio)
        addView(externalRadio, UiTheme.marginTop(activity, 8))
    }

    private fun buildWorkerCard(): View = UiTheme.glassCard(activity, 18).apply {
        val prefs = activity.getSharedPreferences("andserver", Context.MODE_PRIVATE)
        val power = DevicePowerManager(activity)
        addView(UiTheme.label(activity, "CONEXÕES SIMULTÂNEAS (WORKERS)", 12, UiTheme.textPrimary, bold = true))
        addView(UiTheme.label(activity, "Gerencia a concorrência de CPU adaptada ao hardware.", 12, UiTheme.textMuted).apply {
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
                val changed = prefs.getInt("workers", power.cpuCores) != options[position]
                prefs.edit().putInt("workers", options[position]).apply()
                if (changed) onRestartServer(false)
            }
        }
        addView(spinner)
    }

    private fun buildScreenCard(): View = UiTheme.glassCard(activity, 18).apply {
        val prefs = activity.getSharedPreferences("andserver", Context.MODE_PRIVATE)
        addView(UiTheme.label(activity, "MANTER TELA LIGADA", 12, UiTheme.textPrimary, bold = true))
        addView(UiTheme.label(activity, "Impede que o Android suspenda a rede Wi-Fi durante transferências longas ou apresentações.", 12, UiTheme.textMuted).apply {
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

    private fun buildSiteManagerCard(onTypeChanged: (String) -> Unit): View = UiTheme.glassCard(activity, 18).apply {
        val prefs = activity.getSharedPreferences("andserver", Context.MODE_PRIVATE)
        val loc = prefs.getString("storage_location", "internal") ?: "internal"
        val baseDir = if (loc == "external") (activity.getExternalFilesDir(null) ?: activity.filesDir) else activity.filesDir
        val hostedDir = File(baseDir, "hosted")
        val wwwDir = File(hostedDir, "www")
        val fileCount = if (wwwDir.exists()) wwwDir.walkTopDown().count { it.isFile } else 0

        addView(UiTheme.label(activity, "🌐 SITE WEB HOSPEDADO (PASTA WWW)", 12, UiTheme.mint, bold = true))
        addView(UiTheme.label(activity, "Hospede um site estático ou Single Page Application completo no dispositivo (/hosted/www). Atualmente $fileCount arquivo(s) presentes no site.", 12, UiTheme.textMuted).apply {
            setPadding(0, UiTheme.dp(activity, 4), 0, UiTheme.dp(activity, 12))
            setLineSpacing(UiTheme.dp(activity, 3).toFloat(), 1f)
        })

        val btnRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }

        val resetSiteBtn = UiTheme.glassButton(activity, "RESTAURAR SITE", isPrimary = false) {
            SiteTemplateManager.createDefaultSiteFiles(hostedDir, overwrite = true)
            Toast.makeText(activity, "Site padrão restaurado em /hosted/www com sucesso!", Toast.LENGTH_SHORT).show()
            onRefreshScreen()
        }
        btnRow.addView(resetSiteBtn, LinearLayout.LayoutParams(0, UiTheme.dp(activity, 42), 1f))

        val useProfileBtn = UiTheme.glassButton(activity, "ATIVAR SITE", isPrimary = false) {
            prefs.edit().putString("type", "site").apply()
            onTypeChanged("site")
            Toast.makeText(activity, "Perfil 'Site Web Hospedado' ativado!", Toast.LENGTH_SHORT).show()
            onRestartServer(true)
        }
        btnRow.addView(useProfileBtn, LinearLayout.LayoutParams(0, UiTheme.dp(activity, 42), 1f).apply {
            leftMargin = UiTheme.dp(activity, 8)
        })

        addView(btnRow)
    }

    private fun buildDriveCard(onTypeChanged: (String) -> Unit): View = UiTheme.glassCard(activity, 18).apply {
        val prefs = activity.getSharedPreferences("andserver", Context.MODE_PRIVATE)
        addView(UiTheme.label(activity, "💾 DRIVE NA REDE LOCAL (WEBDAV & NUVEM)", 12, UiTheme.mint, bold = true))
        addView(UiTheme.label(activity, "Mapeie este dispositivo como unidade de disco (Ex: Z:\\) no Windows Explorer ou Mac Finder sem cabos.", 12, UiTheme.textMuted).apply {
            setPadding(0, UiTheme.dp(activity, 4), 0, UiTheme.dp(activity, 12))
            setLineSpacing(UiTheme.dp(activity, 3).toFloat(), 1f)
        })

        val btnRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }

        val copyWebdavBtn = UiTheme.glassButton(activity, "COPIAR URL WEBDAV", isPrimary = false) {
            val lan = FormatUtils.getLanAddress()
            val port = prefs.getInt("port", ServerService.DEFAULT_TLS_PORT)
            val url = "https://$lan:$port"
            val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("URL WebDAV", url))
            Toast.makeText(activity, "URL WebDAV copiada:\n$url", Toast.LENGTH_LONG).show()
        }
        btnRow.addView(copyWebdavBtn, LinearLayout.LayoutParams(0, UiTheme.dp(activity, 42), 1f))

        val useDriveBtn = UiTheme.glassButton(activity, "ATIVAR DRIVE", isPrimary = false) {
            prefs.edit().putString("type", "drive").apply()
            onTypeChanged("drive")
            Toast.makeText(activity, "Perfil 'Drive na Rede Local' ativado!", Toast.LENGTH_SHORT).show()
            onRestartServer(true)
        }
        btnRow.addView(useDriveBtn, LinearLayout.LayoutParams(0, UiTheme.dp(activity, 42), 1f).apply {
            leftMargin = UiTheme.dp(activity, 8)
        })

        addView(btnRow)
    }

    private fun buildStreamingCard(onTypeChanged: (String) -> Unit): View = UiTheme.glassCard(activity, 18).apply {
        val prefs = activity.getSharedPreferences("andserver", Context.MODE_PRIVATE)
        addView(UiTheme.label(activity, "🎬 STREAMING DE MÍDIA & SMART TV (M3U)", 12, UiTheme.skyBlue, bold = true))
        addView(UiTheme.label(activity, "Transmita vídeos e músicas armazenados no celular para Smart TVs, VLC e Kodi via playlist M3U dinâmica.", 12, UiTheme.textMuted).apply {
            setPadding(0, UiTheme.dp(activity, 4), 0, UiTheme.dp(activity, 12))
            setLineSpacing(UiTheme.dp(activity, 3).toFloat(), 1f)
        })

        val btnRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }

        val copyM3uBtn = UiTheme.glassButton(activity, "COPIAR M3U", isPrimary = false) {
            val lan = FormatUtils.getLanAddress()
            val port = prefs.getInt("port", ServerService.DEFAULT_TLS_PORT)
            val url = "https://$lan:$port/stream/playlist.m3u"
            val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("URL Playlist M3U", url))
            Toast.makeText(activity, "URL M3U copiada:\n$url\nAbra no VLC ou Smart TV!", Toast.LENGTH_LONG).show()
        }
        btnRow.addView(copyM3uBtn, LinearLayout.LayoutParams(0, UiTheme.dp(activity, 42), 1f))

        val useStreamBtn = UiTheme.glassButton(activity, "ATIVAR STREAMING", isPrimary = false) {
            prefs.edit().putString("type", "streaming").apply()
            onTypeChanged("streaming")
            Toast.makeText(activity, "Perfil 'Streaming de Mídia' ativado!", Toast.LENGTH_SHORT).show()
            onRestartServer(true)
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
        addView(UiTheme.label(activity, "Os arquivos enviados ficam guardados em ${if (loc == "external") "Cartão SD / Externo" else "Interno Privado"}.", 12, UiTheme.textMuted).apply {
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
