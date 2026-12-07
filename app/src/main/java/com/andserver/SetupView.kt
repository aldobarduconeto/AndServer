package com.andserver

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.Switch
import android.widget.Toast

/**
 * Gerenciador e Criador Multi-Servidor (SetupView) com design Liquid Glass.
 * Permite criar quantos servidores forem necessários no mesmo aparelho, escolher entre 14 tipos de servidores,
 * isolar diretórios/armazenamentos por instância, definir portas exclusivas e configurar segurança.
 */
class SetupView(
    private val activity: Activity,
    private val onSaved: (ServerConfig, Boolean) -> Unit,
    private val onDeleted: (String) -> Unit
) {
    private var scopeRadios: List<RadioButton> = emptyList()
    private val fileChecks = linkedMapOf<String, CheckBox>()
    private var activeCategory = "Todos"

    fun render(
        container: LinearLayout,
        isTablet: Boolean,
        allServers: List<ServerConfig>,
        editingConfig: ServerConfig,
        isNewDraft: Boolean,
        onSelectInstance: (String) -> Unit,
        onCreateNewDraft: () -> Unit
    ) {
        container.removeAllViews()

        var currentName = editingConfig.name
        var selectedType = editingConfig.type
        var selectedScope = editingConfig.networkScope
        var selectedStorage = editingConfig.storageLocation
        var currentSubFolder = editingConfig.subFolder
        var currentPort = editingConfig.port
        var autoStart = editingConfig.autoStart
        var useTls = editingConfig.useTls
        val filters = LinkedHashSet<String>(editingConfig.filters.ifEmpty { setOf("all") })

        var portInputRef: EditText? = null
        var nameInputRef: EditText? = null
        var tlsSwitchRef: Switch? = null

        // Cabeçalho e barra seletora horizontal de instâncias + "+ Novo Servidor"
        container.addView(UiTheme.label(activity, "GERENCIADOR MULTI-SERVIDOR", 11, UiTheme.mint, bold = true).apply {
            setPadding(UiTheme.dp(activity, 2), 0, 0, UiTheme.dp(activity, 4))
        })
        container.addView(UiTheme.label(
            activity,
            "Crie vários servidores no mesmo dispositivo com portas, pastas e funcionalidades independentes.",
            13,
            UiTheme.textMuted
        ).apply {
            setPadding(UiTheme.dp(activity, 2), 0, 0, UiTheme.dp(activity, 12))
        })

        val scrollStrip = HorizontalScrollView(activity).apply {
            isHorizontalScrollBarEnabled = false
        }
        val stripRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, UiTheme.dp(activity, 8))
        }

        allServers.forEach { srv ->
            val isCurrent = !isNewDraft && srv.id == editingConfig.id
            val prof = ServerProfiles.get(srv.type)
            val chip = Button(activity).apply {
                text = "${prof.icon} ${srv.name} (:${srv.port})"
                textSize = 12f
                isAllCaps = false
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                setTextColor(if (isCurrent) Color.WHITE else UiTheme.textMuted)
                background = UiTheme.roundedDrawable(
                    activity,
                    if (isCurrent) UiTheme.mintDark else UiTheme.panel,
                    if (isCurrent) UiTheme.mint else UiTheme.panelBorder,
                    UiTheme.dp(activity, if (isCurrent) 2 else 1),
                    UiTheme.dp(activity, 12).toFloat()
                )
                setPadding(UiTheme.dp(activity, 14), UiTheme.dp(activity, 8), UiTheme.dp(activity, 14), UiTheme.dp(activity, 8))
                setOnClickListener { onSelectInstance(srv.id) }
            }
            stripRow.addView(chip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, UiTheme.dp(activity, 40)).apply {
                rightMargin = UiTheme.dp(activity, 8)
            })
        }

        val addNewChip = Button(activity).apply {
            text = "➕ Novo Servidor"
            textSize = 12f
            isAllCaps = false
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(if (isNewDraft) Color.WHITE else UiTheme.mint)
            background = UiTheme.roundedDrawable(
                activity,
                if (isNewDraft) UiTheme.skyBlueDark else UiTheme.glassInnerBg,
                if (isNewDraft) UiTheme.skyBlue else UiTheme.mint,
                UiTheme.dp(activity, if (isNewDraft) 2 else 1),
                UiTheme.dp(activity, 12).toFloat()
            )
            setPadding(UiTheme.dp(activity, 14), UiTheme.dp(activity, 8), UiTheme.dp(activity, 14), UiTheme.dp(activity, 8))
            setOnClickListener { onCreateNewDraft() }
        }
        stripRow.addView(addNewChip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, UiTheme.dp(activity, 40)))
        scrollStrip.addView(stripRow)
        container.addView(scrollStrip)

        // Cartão 1: Identidade da Instância & Isolamento de Pasta
        val identityCard = UiTheme.glassCard(activity, 18).apply {
            val modeBadgeText = if (isNewDraft) "✨ CRIANDO NOVO SERVIDOR" else "✏️ EDITANDO SERVIDOR EXISTENTE"
            addView(UiTheme.label(activity, modeBadgeText, 11, if (isNewDraft) UiTheme.skyBlue else UiTheme.mint, bold = true))

            addView(UiTheme.label(activity, "Nome Personalizado do Servidor", 13, UiTheme.textPrimary, bold = true).apply {
                setPadding(0, UiTheme.dp(activity, 10), 0, UiTheme.dp(activity, 6))
            })
            val nameInput = EditText(activity).apply {
                setText(currentName)
                hint = "Ex: Servidor FTP, Galeria Pessoal, Webhook API..."
                isSingleLine = true
                setTextColor(UiTheme.textPrimary)
                setHintTextColor(UiTheme.textSubtle)
                textSize = 14f
                setPadding(UiTheme.dp(activity, 14), UiTheme.dp(activity, 10), UiTheme.dp(activity, 14), UiTheme.dp(activity, 10))
                background = UiTheme.roundedDrawable(activity, UiTheme.panelAlt, UiTheme.panelBorder, UiTheme.dp(activity, 1), UiTheme.dp(activity, 10).toFloat())
            }
            nameInputRef = nameInput
            addView(nameInput, LinearLayout.LayoutParams(-1, UiTheme.dp(activity, 46)))

            addView(UiTheme.label(activity, "Subpasta Isolada (Opcional - separa os arquivos deste servidor)", 13, UiTheme.textPrimary, bold = true).apply {
                setPadding(0, UiTheme.dp(activity, 12), 0, UiTheme.dp(activity, 4))
            })
            addView(UiTheme.label(activity, "Em branco = usa /hosted compartilhado. Preencha (ex: fotos, ftp_dados, site2) para criar uma raiz exclusiva.", 11, UiTheme.textSubtle).apply {
                setPadding(0, 0, 0, UiTheme.dp(activity, 6))
            })
            val folderInput = EditText(activity).apply {
                setText(currentSubFolder)
                hint = "Em branco (/hosted) ou nome da subpasta"
                isSingleLine = true
                setTextColor(UiTheme.textPrimary)
                setHintTextColor(UiTheme.textSubtle)
                textSize = 14f
                setPadding(UiTheme.dp(activity, 14), UiTheme.dp(activity, 10), UiTheme.dp(activity, 14), UiTheme.dp(activity, 10))
                background = UiTheme.roundedDrawable(activity, UiTheme.panelAlt, UiTheme.panelBorder, UiTheme.dp(activity, 1), UiTheme.dp(activity, 10).toFloat())
                setOnFocusChangeListener { _, hasFocus ->
                    if (!hasFocus) currentSubFolder = ServerRepository.sanitizeSubFolder(text.toString())
                }
            }
            addView(folderInput, LinearLayout.LayoutParams(-1, UiTheme.dp(activity, 46)))

            // Escolha de armazenamento específico para esta instância
            addView(UiTheme.label(activity, "Partição de Armazenamento desta Instância", 13, UiTheme.textPrimary, bold = true).apply {
                setPadding(0, UiTheme.dp(activity, 12), 0, UiTheme.dp(activity, 6))
            })
            val storageRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
            lateinit var btnInternal: Button
            lateinit var btnExternal: Button
            fun refreshStorageButtons() {
                val intSel = selectedStorage == "internal"
                btnInternal.setTextColor(if (intSel) Color.WHITE else UiTheme.textMuted)
                btnInternal.background = UiTheme.roundedDrawable(activity, if (intSel) UiTheme.mintDark else UiTheme.panelAlt, if (intSel) UiTheme.mint else UiTheme.panelBorder, UiTheme.dp(activity, 1), UiTheme.dp(activity, 10).toFloat())
                btnExternal.setTextColor(if (!intSel) Color.WHITE else UiTheme.textMuted)
                btnExternal.background = UiTheme.roundedDrawable(activity, if (!intSel) UiTheme.skyBlueDark else UiTheme.panelAlt, if (!intSel) UiTheme.skyBlue else UiTheme.panelBorder, UiTheme.dp(activity, 1), UiTheme.dp(activity, 10).toFloat())
            }
            btnInternal = Button(activity).apply {
                text = "📱 Memória Interna"
                textSize = 12f
                isAllCaps = false
                setOnClickListener { selectedStorage = "internal"; refreshStorageButtons() }
            }
            btnExternal = Button(activity).apply {
                text = "💾 Cartão SD / Externo"
                textSize = 12f
                isAllCaps = false
                setOnClickListener { selectedStorage = "external"; refreshStorageButtons() }
            }
            refreshStorageButtons()
            storageRow.addView(btnInternal, LinearLayout.LayoutParams(0, UiTheme.dp(activity, 40), 1f))
            storageRow.addView(btnExternal, LinearLayout.LayoutParams(0, UiTheme.dp(activity, 40), 1f).apply { leftMargin = UiTheme.dp(activity, 8) })
            addView(storageRow)

            val autoStartCheck = CheckBox(activity).apply {
                text = "Incluir ao clicar em 'Iniciar Todos' e no Auto-Boot"
                textSize = 12.5f
                setTextColor(UiTheme.textPrimary)
                buttonTintList = ColorStateList.valueOf(UiTheme.mint)
                isChecked = autoStart
                setOnCheckedChangeListener { _, checked -> autoStart = checked }
            }
            addView(autoStartCheck, UiTheme.marginTop(activity, 10))

            // Guarda referência de leitura no tag
            tag = Pair(nameInput, folderInput)
        }
        container.addView(identityCard, UiTheme.marginTop(activity, 6))

        // Cartão 2: Alcance de Rede (LAN vs Internet)
        container.addView(UiTheme.label(activity, "ALCANCE DE REDE (LOCAL VS. INTERNET)", 11, UiTheme.textSubtle, bold = true).apply {
            setPadding(0, UiTheme.dp(activity, 16), 0, UiTheme.dp(activity, 6))
        })
        val scopes = listOf(
            Triple("local", "🏠 Apenas Rede Local (LAN)", "Aceita apenas dispositivos na mesma Wi-Fi/Ethernet. Bloqueia IPs externos automaticamente."),
            Triple("internet", "🌍 Toda a Internet (Público / WAN)", "Acessível globalmente com detecção de IP público e escudo anti-força bruta.")
        )
        scopeRadios = scopes.map { (id, title, desc) ->
            buildScopeCard(id, title, desc, selectedScope) { chosenId ->
                selectedScope = chosenId
            }.also { container.addView(it, UiTheme.marginTop(activity, 6)) }
        }

        // Cartão 3: Catálogo de 14 Tipos de Servidores (com filtro por categoria) & Filtros de Arquivo
        val profilesContainer = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }

        fun rebuildProfilesList() {
            profilesContainer.removeAllViews()
            val categories = listOf("Todos", "Arquivos & Rede", "Mídia & Visual", "Colaboração", "Dev & Infra")
            val catScroll = HorizontalScrollView(activity).apply { isHorizontalScrollBarEnabled = false }
            val catRow = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, 0, 0, UiTheme.dp(activity, 6))
            }
            categories.forEach { cat ->
                val isCat = activeCategory == cat
                val b = Button(activity).apply {
                    text = if (cat == "Todos") "Todos (${ServerProfiles.ALL.size})" else cat
                    textSize = 11f
                    isAllCaps = false
                    typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                    setTextColor(if (isCat) Color.WHITE else UiTheme.textMuted)
                    background = UiTheme.roundedDrawable(
                        activity,
                        if (isCat) UiTheme.mintDark else UiTheme.panel,
                        if (isCat) UiTheme.mint else UiTheme.panelBorder,
                        UiTheme.dp(activity, 1),
                        UiTheme.dp(activity, 10).toFloat()
                    )
                    setPadding(UiTheme.dp(activity, 12), UiTheme.dp(activity, 4), UiTheme.dp(activity, 12), UiTheme.dp(activity, 4))
                    setOnClickListener {
                        activeCategory = cat
                        rebuildProfilesList()
                    }
                }
                catRow.addView(b, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, UiTheme.dp(activity, 32)).apply {
                    rightMargin = UiTheme.dp(activity, 6)
                })
            }
            catScroll.addView(catRow)
            profilesContainer.addView(catScroll)

            val visibleProfiles = ServerProfiles.ALL.filter {
                activeCategory == "Todos" || it.category == activeCategory || it.id == selectedType
            }

            visibleProfiles.forEach { profile ->
                val card = buildProfileCard(
                    profile = profile,
                    isSelected = selectedType == profile.id
                ) { chosen ->
                    val previousProfile = ServerProfiles.get(selectedType)
                    selectedType = chosen.id
                    useTls = chosen.defaultTls
                    tlsSwitchRef?.isEnabled = chosen.id != "ftp"
                    tlsSwitchRef?.isChecked = useTls

                    // Sugere porta livre automaticamente ao trocar o tipo em novo servidor (ou se a porta atual era a padrão do tipo anterior)
                    val typedPort = portInputRef?.text?.toString()?.toIntOrNull()
                    if (isNewDraft || typedPort == previousProfile.defaultPort) {
                        val freePort = ServerRepository.suggestAvailablePort(activity, chosen.defaultPort, editingConfig.id)
                        currentPort = freePort
                        portInputRef?.setText(freePort.toString())
                    }

                    // Atualiza nome sugerido se o usuário ainda não digitou um nome customizado diferente
                    val curTypedName = nameInputRef?.text?.toString()?.trim().orEmpty()
                    if (curTypedName.isEmpty() || curTypedName.startsWith(previousProfile.shortName)) {
                        val sameCount = allServers.count { it.type == chosen.id && it.id != editingConfig.id }
                        val nextName = if (sameCount == 0) chosen.shortName else "${chosen.shortName} #${sameCount + 1}"
                        nameInputRef?.setText(nextName)
                    }
                    rebuildProfilesList()
                }
                profilesContainer.addView(card, UiTheme.marginTop(activity, 8))
            }
        }

        if (isTablet) {
            val columns = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
            val leftCol = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            val rightCol = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }

            leftCol.addView(UiTheme.label(activity, "TIPO E FUNCIONALIDADE DO SERVIDOR (14 TIPOS)", 11, UiTheme.mint, bold = true).apply {
                setPadding(0, UiTheme.dp(activity, 16), 0, UiTheme.dp(activity, 8))
            })
            leftCol.addView(profilesContainer)

            rightCol.addView(UiTheme.label(activity, "FORMATOS DE ARQUIVO PERMITIDOS", 11, UiTheme.textSubtle, bold = true).apply {
                setPadding(0, UiTheme.dp(activity, 16), 0, UiTheme.dp(activity, 8))
            })
            buildFileFilters(rightCol, filters)

            columns.addView(leftCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.2f))
            columns.addView(View(activity), LinearLayout.LayoutParams(UiTheme.dp(activity, 20), 1))
            columns.addView(rightCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.95f))
            container.addView(columns)
        } else {
            container.addView(UiTheme.label(activity, "TIPO E FUNCIONALIDADE DO SERVIDOR (14 TIPOS)", 11, UiTheme.mint, bold = true).apply {
                setPadding(0, UiTheme.dp(activity, 18), 0, UiTheme.dp(activity, 8))
            })
            container.addView(profilesContainer)

            container.addView(UiTheme.label(activity, "FORMATOS DE ARQUIVO PERMITIDOS", 11, UiTheme.mint, bold = true).apply {
                setPadding(0, UiTheme.dp(activity, 20), 0, UiTheme.dp(activity, 6))
            })
            buildFileFilters(container, filters)
        }
        rebuildProfilesList()

        // Cartão 4: Porta Exclusiva, TLS, Senha e Ações
        val networkCard = UiTheme.card(activity).apply {
            addView(UiTheme.label(activity, "PORTA EXCLUSIVA, PROTOCOLO E SEGURANÇA", 11, UiTheme.textSubtle, bold = true))

            addView(UiTheme.label(activity, "Porta TCP Exclusiva (1024 a 65535)", 13, UiTheme.textPrimary, bold = true).apply {
                setPadding(0, UiTheme.dp(activity, 12), 0, UiTheme.dp(activity, 6))
            })
            val portInput = EditText(activity).apply {
                setText(currentPort.toString())
                inputType = InputType.TYPE_CLASS_NUMBER
                isSingleLine = true
                setTextColor(UiTheme.textPrimary)
                textSize = 15f
                setPadding(UiTheme.dp(activity, 14), UiTheme.dp(activity, 12), UiTheme.dp(activity, 14), UiTheme.dp(activity, 12))
                background = UiTheme.roundedDrawable(activity, UiTheme.panelAlt, UiTheme.panelBorder, UiTheme.dp(activity, 1), UiTheme.dp(activity, 10).toFloat())
            }
            portInputRef = portInput
            addView(portInput, LinearLayout.LayoutParams(-1, UiTheme.dp(activity, 48)))

            val tlsSwitch = Switch(activity).apply {
                text = "Criptografia HTTPS / TLS 1.3 (desmarque para HTTP puro / Proxy)"
                textSize = 12.5f
                setTextColor(UiTheme.textPrimary)
                isEnabled = selectedType != "ftp"
                isChecked = if (selectedType == "ftp") false else useTls
                setPadding(0, UiTheme.dp(activity, 12), 0, UiTheme.dp(activity, 4))
                setOnCheckedChangeListener { _, checked -> useTls = checked }
            }
            tlsSwitchRef = tlsSwitch
            addView(tlsSwitch)

            addView(UiTheme.label(activity, "Senha de Acesso desta Instância (Opcional)", 13, UiTheme.textPrimary, bold = true).apply {
                setPadding(0, UiTheme.dp(activity, 12), 0, UiTheme.dp(activity, 4))
            })
            addView(UiTheme.label(activity, "Em branco = acesso livre na rede. Mínimo de 8 caracteres para ativar autenticação.", 11, UiTheme.textSubtle).apply {
                setPadding(0, 0, 0, UiTheme.dp(activity, 6))
            })
            val passwordInput = EditText(activity).apply {
                hint = "Mínimo 8 caracteres (ou em branco)"
                setText(editingConfig.password)
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                isSingleLine = true
                setTextColor(UiTheme.textPrimary)
                setHintTextColor(UiTheme.textSubtle)
                textSize = 15f
                setPadding(UiTheme.dp(activity, 14), UiTheme.dp(activity, 12), UiTheme.dp(activity, 14), UiTheme.dp(activity, 12))
                background = UiTheme.roundedDrawable(activity, UiTheme.panelAlt, UiTheme.panelBorder, UiTheme.dp(activity, 1), UiTheme.dp(activity, 10).toFloat())
            }
            addView(passwordInput, LinearLayout.LayoutParams(-1, UiTheme.dp(activity, 48)))

            fun buildValidatedConfig(): ServerConfig? {
                val portVal = portInput.text.toString().toIntOrNull()
                if (portVal == null || portVal !in 1024..65535) {
                    portInput.error = "Use uma porta entre 1024 e 65535"
                    return null
                }
                val conflict = ServerRepository.findPortConflict(activity, portVal, editingConfig.id)
                if (conflict != null) {
                    portInput.error = "A porta $portVal já está em uso por '${conflict.name}'"
                    Toast.makeText(activity, "Escolha outra porta: $portVal já pertence a '${conflict.name}'", Toast.LENGTH_LONG).show()
                    return null
                }
                val pwd = passwordInput.text.toString()
                if (pwd.isNotEmpty() && pwd.length < 8) {
                    passwordInput.error = "A senha deve ter ao menos 8 caracteres ou ficar vazia"
                    return null
                }
                @Suppress("UNCHECKED_CAST")
                val pair = identityCard.tag as Pair<EditText, EditText>
                val finalName = pair.first.text.toString().trim().ifBlank { ServerProfiles.shortNameOf(selectedType) }
                val finalSub = ServerRepository.sanitizeSubFolder(pair.second.text.toString())
                val finalFilters = if (filters.isEmpty()) setOf("all") else filters.toSet()

                return editingConfig.copy(
                    name = finalName,
                    port = portVal,
                    type = selectedType,
                    filters = finalFilters,
                    password = pwd,
                    networkScope = selectedScope,
                    storageLocation = selectedStorage,
                    subFolder = finalSub,
                    autoStart = autoStart,
                    useTls = if (selectedType == "ftp") false else useTls
                )
            }

            val saveAndStartBtn = Button(activity).apply {
                text = if (isNewDraft) "CRIAR E INICIAR SERVIDOR" else "SALVAR E INICIAR / REINICIAR"
                textSize = 13f
                isAllCaps = false
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                setTextColor(UiTheme.bg)
                background = UiTheme.roundedDrawable(activity, UiTheme.mint, 0, 0, UiTheme.dp(activity, 12).toFloat())
                setOnClickListener {
                    val cfg = buildValidatedConfig() ?: return@setOnClickListener
                    ServerRepository.upsert(activity, cfg)
                    Toast.makeText(activity, "Servidor '${cfg.name}' salvo na porta ${cfg.port}!", Toast.LENGTH_SHORT).show()
                    onSaved(cfg, true)
                }
            }
            addView(saveAndStartBtn, UiTheme.marginTop(activity, 18))

            val secondaryRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }

            val saveOnlyBtn = UiTheme.glassButton(activity, "SALVAR CONFIGURAÇÃO", isPrimary = false) {
                val cfg = buildValidatedConfig() ?: return@glassButton
                ServerRepository.upsert(activity, cfg)
                Toast.makeText(activity, "Servidor '${cfg.name}' salvo!", Toast.LENGTH_SHORT).show()
                onSaved(cfg, false)
            }
            secondaryRow.addView(saveOnlyBtn, LinearLayout.LayoutParams(0, UiTheme.dp(activity, 44), 1.2f))

            if (!isNewDraft && allServers.size > 1) {
                val deleteBtn = Button(activity).apply {
                    text = "EXCLUIR"
                    textSize = 12f
                    isAllCaps = false
                    typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                    setTextColor(UiTheme.rose)
                    background = UiTheme.roundedDrawable(activity, UiTheme.roseDark, UiTheme.rose, UiTheme.dp(activity, 1), UiTheme.dp(activity, 12).toFloat())
                    setOnClickListener {
                        onDeleted(editingConfig.id)
                    }
                }
                secondaryRow.addView(deleteBtn, LinearLayout.LayoutParams(0, UiTheme.dp(activity, 44), 0.7f).apply {
                    leftMargin = UiTheme.dp(activity, 8)
                })
            }

            addView(secondaryRow, UiTheme.marginTop(activity, 10))
        }

        container.addView(networkCard, UiTheme.marginTop(activity, 16))
    }

    private fun buildScopeCard(
        id: String,
        title: String,
        desc: String,
        currentScope: String,
        onSelect: (String) -> Unit
    ): RadioButton {
        val radio = RadioButton(activity).apply {
            text = "$title\n$desc"
            textSize = 13f
            setTextColor(UiTheme.textPrimary)
            buttonTintList = ColorStateList.valueOf(if (id == "internet") UiTheme.skyBlue else UiTheme.mint)
            isChecked = currentScope == id
            setPadding(UiTheme.dp(activity, 10), UiTheme.dp(activity, 10), UiTheme.dp(activity, 10), UiTheme.dp(activity, 10))
            background = UiTheme.roundedDrawable(
                activity,
                UiTheme.panel,
                if (currentScope == id) (if (id == "internet") UiTheme.skyBlue else UiTheme.mint) else UiTheme.panelBorder,
                UiTheme.dp(activity, 1),
                UiTheme.dp(activity, 12).toFloat()
            )
        }
        radio.setOnClickListener {
            onSelect(id)
            scopeRadios.forEach { item ->
                val checked = item == radio
                item.isChecked = checked
                item.background = UiTheme.roundedDrawable(
                    activity,
                    UiTheme.panel,
                    if (checked) (if (id == "internet") UiTheme.skyBlue else UiTheme.mint) else UiTheme.panelBorder,
                    UiTheme.dp(activity, 1),
                    UiTheme.dp(activity, 12).toFloat()
                )
            }
        }
        return radio
    }

    private fun buildProfileCard(
        profile: ServerProfile,
        isSelected: Boolean,
        onSelect: (ServerProfile) -> Unit
    ): View {
        return LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = UiTheme.roundedDrawable(
                activity,
                if (isSelected) Color.argb(200, 18, 32, 52) else UiTheme.panel,
                if (isSelected) UiTheme.mint else UiTheme.panelBorder,
                UiTheme.dp(activity, if (isSelected) 2 else 1),
                UiTheme.dp(activity, 14).toFloat()
            )
            val pad = UiTheme.dp(activity, 12)
            setPadding(pad, pad, pad, pad)
            isClickable = true
            isFocusable = true
            setOnClickListener { onSelect(profile) }

            val topRow = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val indicator = if (isSelected) "◉ " else "○ "
            topRow.addView(UiTheme.label(activity, indicator, 13, if (isSelected) UiTheme.mint else UiTheme.textSubtle, bold = true))
            topRow.addView(UiTheme.label(activity, "${profile.icon} ${profile.name}", 13, UiTheme.textPrimary, bold = true).apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            val protoBadge = UiTheme.label(activity, "${profile.protocol} · :${profile.defaultPort}", 10, UiTheme.skyBlue, bold = true)
            topRow.addView(protoBadge)
            addView(topRow)

            addView(UiTheme.label(activity, profile.description, 12, UiTheme.textMuted).apply {
                setPadding(UiTheme.dp(activity, 18), UiTheme.dp(activity, 4), 0, 0)
            })
        }
    }

    private fun buildFileFilters(container: ViewGroup, filters: LinkedHashSet<String>) {
        val choices = listOf(
            "all" to "Todos os tipos de arquivo",
            "images" to "Imagens (JPG, PNG, GIF, WebP, SVG)",
            "documents" to "Documentos (PDF, DOCX, TXT, HTML)",
            "audio" to "Músicas e Áudio (MP3, WAV, AAC, FLAC)",
            "video" to "Vídeos (MP4, MKV, WebM, AVI)",
            "archives" to "Arquivos compactados (ZIP, RAR, 7Z, TAR)"
        )
        fileChecks.clear()
        choices.forEach { (id, title) ->
            val filterId = id
            val filterCard = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = UiTheme.roundedDrawable(activity, UiTheme.panel, UiTheme.panelBorder, UiTheme.dp(activity, 1), UiTheme.dp(activity, 10).toFloat())
                setPadding(UiTheme.dp(activity, 10), UiTheme.dp(activity, 6), UiTheme.dp(activity, 10), UiTheme.dp(activity, 6))

                val check = CheckBox(activity).apply {
                    text = title
                    textSize = 13f
                    setTextColor(UiTheme.textPrimary)
                    buttonTintList = ColorStateList.valueOf(UiTheme.mint)
                    isChecked = filterId in filters
                    setOnCheckedChangeListener { _, checked ->
                        if (filterId == "all") {
                            if (checked) {
                                filters.clear()
                                filters.add("all")
                                fileChecks.forEach { (key, chk) -> if (key != "all") chk.isChecked = false }
                            } else {
                                filters.remove("all")
                            }
                        } else {
                            if (checked) {
                                filters.remove("all")
                                fileChecks["all"]?.isChecked = false
                                filters.add(filterId)
                            } else {
                                filters.remove(filterId)
                            }
                        }
                    }
                }
                fileChecks[filterId] = check
                addView(check)
            }
            container.addView(filterCard, UiTheme.marginTop(activity, 6))
        }
    }
}
