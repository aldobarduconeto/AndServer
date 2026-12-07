package com.andserver

import java.io.BufferedOutputStream
import java.net.Socket

/**
 * Contrato comum para qualquer instância de servidor gerenciada pelo AndServer
 * (HTTP/HTTPS, WebDAV, Streaming, Proxy, FTP nativo, etc.).
 */
interface ManagedServer {
    val id: String
    val name: String
    val port: Int
    val type: String
    val protocolScheme: String
    fun start()
    fun stop()
    fun isRunning(): Boolean
    fun snapshot(): ServerSnapshot
    fun clearBlockedIps()
}

/**
 * Snapshot imutável do estado operacional de uma instância de servidor AndServer.
 */
data class ServerSnapshot(
    val running: Boolean,
    val port: Int?,
    val requests: Long,
    val clients: Int,
    val files: Int,
    val startedAt: Long,
    val recentEvents: List<String>,
    val type: String,
    val bytesReceived: Long,
    val bytesSent: Long,
    val networkScope: String = "local",
    val publicIp: String? = null,
    val storageLocation: String = "internal",
    val powerProfile: String = "",
    val ramUsedBytes: Long = 0L,
    val ramTotalBytes: Long = 0L,
    val storageFreeBytes: Long = 0L,
    val storageTotalBytes: Long = 0L,
    val batteryTemp: Float = 0.0f,
    val blockedIpsCount: Int = 0,
    val id: String = "srv_default",
    val name: String = "Servidor Principal",
    val scheme: String = "https",
    val subFolder: String = ""
)

/**
 * Visão consolidada de todos os servidores configurados e em execução no dispositivo.
 */
data class ClusterSnapshot(
    val instances: List<ServerSnapshot>,
    val activeCount: Int,
    val totalCount: Int,
    val totalRequests: Long,
    val totalClients: Int,
    val totalBytesReceived: Long,
    val totalBytesSent: Long,
    val totalBlockedIps: Int,
    val powerProfile: String,
    val ramUsedBytes: Long,
    val ramTotalBytes: Long,
    val storageFreeBytes: Long,
    val storageTotalBytes: Long,
    val batteryTemp: Float
)

/**
 * Configuração individual de uma instância de servidor.
 */
data class ServerConfig(
    val port: Int,
    val type: String,
    val filters: Set<String>,
    val workers: Int,
    val password: String,
    val networkScope: String = "local",
    val storageLocation: String = "internal",
    val speedLimitBytesPerSec: Long = 0L,
    val id: String = "srv_default",
    val name: String = ServerProfiles.shortNameOf(type),
    val subFolder: String = "",
    val autoStart: Boolean = true,
    val useTls: Boolean = ServerProfiles.get(type).defaultTls
)

/**
 * Definição centralizada de um perfil/tipo de servidor.
 */
data class ServerProfile(
    val id: String,
    val name: String,
    val shortName: String,
    val category: String,
    val description: String,
    val icon: String = "🌐",
    val defaultPort: Int = 8443,
    val protocol: String = "HTTPS",
    val defaultTls: Boolean = true
)

/**
 * Catálogo expandido de todos os tipos de servidores disponíveis no AndServer.
 */
object ServerProfiles {
    val WEB = ServerProfile(
        id = "web",
        name = "Central Web & Arquivos (Completa)",
        shortName = "Central Web",
        category = "Arquivos & Web",
        description = "Painel web completo com upload drag-and-drop, player multimídia, links temporários e terminal de logs ao vivo.",
        icon = "🌐",
        defaultPort = 8443,
        protocol = "HTTPS"
    )
    val DRIVE = ServerProfile(
        id = "drive",
        name = "Drive na Rede Local (WebDAV)",
        shortName = "Drive WebDAV",
        category = "Arquivos & Rede",
        description = "Mapeie seu celular como unidade de disco local (WebDAV RFC 4918) no Windows Explorer, Mac Finder ou Linux.",
        icon = "💾",
        defaultPort = 8444,
        protocol = "HTTPS / WebDAV"
    )
    val FTP = ServerProfile(
        id = "ftp",
        name = "Servidor FTP Nativo (RFC 959)",
        shortName = "Servidor FTP",
        category = "Arquivos & Rede",
        description = "Protocolo FTP TCP puro com modo passivo (PASV/EPSV), retomada de download e suporte a FileZilla, WinSCP e Explorer.",
        icon = "📡",
        defaultPort = 2121,
        protocol = "FTP / TCP",
        defaultTls = false
    )
    val STREAMING = ServerProfile(
        id = "streaming",
        name = "Servidor de Streaming & Mídia",
        shortName = "Streaming Mídia",
        category = "Mídia & Visual",
        description = "Cinema local com vídeos e músicas via HTTP Range (206) e playlist M3U automática para VLC, Kodi e Smart TVs.",
        icon = "🎬",
        defaultPort = 8445,
        protocol = "HTTPS / M3U"
    )
    val GALLERY = ServerProfile(
        id = "gallery",
        name = "Galeria de Fotos & Álbuns",
        shortName = "Galeria de Fotos",
        category = "Mídia & Visual",
        description = "Portfólio visual responsivo com grade de miniaturas, organização por álbuns, slideshow Lightbox e upload direto de fotos.",
        icon = "🖼️",
        defaultPort = 8446,
        protocol = "HTTPS"
    )
    val SITE = ServerProfile(
        id = "site",
        name = "Site Web Hospedado (HTML / SPA)",
        shortName = "Site Hospedado",
        category = "Arquivos & Web",
        description = "Hospede sites HTML5/CSS3/JS estáticos ou SPAs (React/Vue/Vite) na pasta www com fallback de rotas.",
        icon = "🚀",
        defaultPort = 8447,
        protocol = "HTTPS"
    )
    val FILES = ServerProfile(
        id = "files",
        name = "Índice Direto de Arquivos",
        shortName = "Índice de Arquivos",
        category = "Arquivos & Rede",
        description = "Listagem ultraleve de diretórios com download direto, busca instantânea, exportação ZIP e envio rápido.",
        icon = "📁",
        defaultPort = 8448,
        protocol = "HTTPS"
    )
    val DROPZONE = ServerProfile(
        id = "dropzone",
        name = "Caixa de Coleta (Dropzone Segura)",
        shortName = "Caixa de Coleta",
        category = "Colaboração",
        description = "Portal exclusivo de recebimento cego (Write-Only): convidados enviam arquivos sem visualizar ou apagar arquivos existentes.",
        icon = "📥",
        defaultPort = 8449,
        protocol = "HTTPS"
    )
    val CLIPBOARD = ServerProfile(
        id = "clipboard",
        name = "Clipboard, Pastebin & Notas",
        shortName = "Clipboard & Notas",
        category = "Colaboração",
        description = "Compartilhe textos, trechos de código e links instantaneamente entre PC e celular com sincronização em tempo real e QR Code.",
        icon = "📋",
        defaultPort = 8450,
        protocol = "HTTPS / WSS"
    )
    val CHAT = ServerProfile(
        id = "chat",
        name = "Servidor de Chat em Tempo Real",
        shortName = "Chat LAN/WAN",
        category = "Colaboração",
        description = "Sala de bate-papo criptografada via WebSocket para equipes, eventos ou rede local com troca de mensagens e anexos.",
        icon = "💬",
        defaultPort = 8451,
        protocol = "HTTPS / WSS"
    )
    val API = ServerProfile(
        id = "api",
        name = "Servidor de API REST & WebSocket",
        shortName = "Servidor API",
        category = "Dev & Infra",
        description = "Endpoints JSON estruturados (/api/status, /api/files, /api/system, /api/media) e console interativo para automações.",
        icon = "⚡",
        defaultPort = 8452,
        protocol = "HTTPS / JSON"
    )
    val WEBHOOK = ServerProfile(
        id = "webhook",
        name = "Inspetor de Webhooks & Mock API",
        shortName = "Webhook & Mock",
        category = "Dev & Infra",
        description = "Capture e inspecione requisições HTTP (headers, query, JSON/body) ao vivo e simule rotas REST customizadas para testes.",
        icon = "🪝",
        defaultPort = 9000,
        protocol = "HTTPS / REST"
    )
    val PROXY = ServerProfile(
        id = "proxy",
        name = "Servidor Proxy HTTP & Gateway",
        shortName = "Proxy HTTP",
        category = "Dev & Infra",
        description = "Gateway Proxy HTTP/CONNECT com arquivo PAC automático para rotear conexões de navegadores e dispositivos na rede.",
        icon = "🔀",
        defaultPort = 8888,
        protocol = "HTTP / CONNECT",
        defaultTls = false
    )
    val MONITOR = ServerProfile(
        id = "monitor",
        name = "Monitor de Telemetria & Prometheus",
        shortName = "Monitor IoT",
        category = "Dev & Infra",
        description = "Painel de diagnóstico de hardware (RAM, Bateria, Térmico, Disco, Rede) com exportador compatível com Prometheus (/metrics).",
        icon = "📊",
        defaultPort = 9090,
        protocol = "HTTPS / Metrics"
    )

    val ALL = listOf(
        WEB, DRIVE, FTP, STREAMING, GALLERY, SITE, FILES,
        DROPZONE, CLIPBOARD, CHAT, API, WEBHOOK, PROXY, MONITOR
    )

    val VALID_IDS: Set<String> = ALL.map { it.id }.toSet()

    fun get(id: String): ServerProfile = ALL.firstOrNull { it.id == id } ?: WEB
    fun nameOf(id: String): String = get(id).name
    fun shortNameOf(id: String): String = get(id).shortName
    fun descOf(id: String): String = get(id).description
    fun iconOf(id: String): String = get(id).icon
}

/**
 * Nota ou snippet compartilhado no servidor Clipboard / Pastebin.
 */
data class ClipboardNote(
    val id: String,
    val title: String,
    val content: String,
    val createdAt: Long,
    val authorIp: String,
    val pinned: Boolean = false
)

/**
 * Mensagem de bate-papo do servidor Chat em Tempo Real.
 */
data class ChatMessage(
    val id: String,
    val sender: String,
    val text: String,
    val attachmentUrl: String? = null,
    val attachmentName: String? = null,
    val timestamp: Long = System.currentTimeMillis()
)

/**
 * Requisição HTTP capturada pelo servidor Inspetor de Webhooks.
 */
data class WebhookCapture(
    val id: String,
    val timestamp: Long,
    val method: String,
    val path: String,
    val query: String,
    val clientIp: String,
    val headers: Map<String, String>,
    val body: String
)

/**
 * Rota simulada configurável no servidor Mock API.
 */
data class MockEndpoint(
    val path: String,
    val method: String = "ANY",
    val statusCode: Int = 200,
    val contentType: String = "application/json; charset=utf-8",
    val responseBody: String = "{\"mock\":true,\"status\":\"ok\"}"
)

/**
 * Controle de bloqueio temporário por tentativas consecutivas inválidas (Brute-Force Shield).
 */
data class IpBlock(var count: Int = 0, var blockedUntil: Long = 0)

/**
 * Link temporário seguro de compartilhamento de arquivo com data de expiração.
 */
data class ShareLink(val relPath: String, val expiresAt: Long)

/**
 * Conexão cliente WebSocket ativa.
 */
data class WebSocketPeer(val socket: Socket, val output: BufferedOutputStream, val lock: Any = Any())

/**
 * Frame RFC 6455 do protocolo WebSocket.
 */
data class WebSocketFrame(val opcode: Int, val fin: Boolean, val payload: ByteArray)
