package com.andserver

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Repositório centralizado para persistência e gerenciamento de múltiplos servidores no mesmo dispositivo.
 * Garante migração transparente da configuração legada de servidor único, validação de portas exclusivas
 * e isolamento opcional de pastas por instância.
 */
object ServerRepository {

    private const val PREFS_NAME = "andserver"
    private const val KEY_SERVERS_JSON = "servers_v2_json"
    private const val KEY_SELECTED_ID = "selected_server_id"

    fun loadAll(context: Context): List<ServerConfig> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_SERVERS_JSON, null)
        if (!raw.isNullOrBlank()) {
            try {
                val arr = JSONArray(raw)
                val list = mutableListOf<ServerConfig>()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    list.add(fromJson(obj, context))
                }
                if (list.isNotEmpty()) return list
            } catch (_: Exception) { }
        }

        // Migração automática do servidor único legado
        val legacyType = prefs.getString("type", "web") ?: "web"
        val legacyPort = prefs.getInt("port", ServerService.DEFAULT_TLS_PORT).coerceIn(1024, 65535)
        val legacyFilters = prefs.getStringSet("filters", null)?.takeIf { it.isNotEmpty() } ?: setOf("all")
        val defaultWorkers = Runtime.getRuntime().availableProcessors().coerceIn(2, 16)
        val legacyWorkers = prefs.getInt("workers", defaultWorkers).coerceIn(2, 32)
        val legacyPassword = prefs.getString("password", "").orEmpty()
        val legacyScope = prefs.getString("network_scope", "local") ?: "local"
        val legacyStorage = prefs.getString("storage_location", "internal") ?: "internal"
        val legacySpeed = prefs.getLong("speed_limit", 0L)

        val migrated = ServerConfig(
            id = "srv_default",
            name = ServerProfiles.shortNameOf(legacyType),
            port = legacyPort,
            type = legacyType,
            filters = legacyFilters,
            workers = legacyWorkers,
            password = legacyPassword,
            networkScope = legacyScope,
            storageLocation = legacyStorage,
            subFolder = "",
            speedLimitBytesPerSec = legacySpeed,
            autoStart = true,
            useTls = ServerProfiles.get(legacyType).defaultTls
        )
        saveAll(context, listOf(migrated))
        return listOf(migrated)
    }

    fun saveAll(context: Context, servers: List<ServerConfig>) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val arr = JSONArray()
        servers.forEach { arr.put(toJson(it)) }

        val editor = prefs.edit().putString(KEY_SERVERS_JSON, arr.toString())
        // Mantém sincronia das chaves globais com o servidor primário para retrocompatibilidade
        servers.firstOrNull()?.let { first ->
            editor.putInt("port", first.port)
                .putString("type", first.type)
                .putStringSet("filters", first.filters)
                .putInt("workers", first.workers)
                .putString("password", first.password)
                .putString("network_scope", first.networkScope)
                .putString("storage_location", first.storageLocation)
        }
        editor.apply()
    }

    fun getById(context: Context, id: String): ServerConfig? =
        loadAll(context).firstOrNull { it.id == id }

    fun getSelectedId(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val all = loadAll(context)
        val saved = prefs.getString(KEY_SELECTED_ID, null)
        return all.firstOrNull { it.id == saved }?.id ?: all.first().id
    }

    fun setSelectedId(context: Context, id: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SELECTED_ID, id)
            .apply()
    }

    fun upsert(context: Context, config: ServerConfig) {
        val current = loadAll(context).toMutableList()
        val idx = current.indexOfFirst { it.id == config.id }
        if (idx >= 0) {
            current[idx] = config
        } else {
            current.add(config)
        }
        saveAll(context, current)
        setSelectedId(context, config.id)
    }

    fun delete(context: Context, id: String): Boolean {
        val current = loadAll(context).toMutableList()
        if (current.size <= 1) return false
        val removed = current.removeAll { it.id == id }
        if (removed) {
            saveAll(context, current)
            if (getSelectedId(context) == id) {
                setSelectedId(context, current.first().id)
            }
        }
        return removed
    }

    /**
     * Sugere a próxima porta livre não utilizada por outros servidores cadastrados.
     */
    fun suggestAvailablePort(context: Context, preferredPort: Int, excludeServerId: String? = null): Int {
        val usedPorts = loadAll(context)
            .filter { it.id != excludeServerId }
            .map { it.port }
            .toSet()

        var candidate = preferredPort.coerceIn(1024, 65500)
        while (candidate in usedPorts && candidate < 65535) {
            candidate++
        }
        return candidate
    }

    /**
     * Verifica se uma porta já está reservada por outra instância cadastrada.
     */
    fun findPortConflict(context: Context, port: Int, excludeServerId: String? = null): ServerConfig? =
        loadAll(context).firstOrNull { it.id != excludeServerId && it.port == port }

    /**
     * Cria um rascunho de nova instância com ID único e porta livre automática.
     */
    fun createDraft(context: Context, type: String = "ftp"): ServerConfig {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val profile = ServerProfiles.get(type)
        val port = suggestAvailablePort(context, profile.defaultPort)
        val existingSameType = loadAll(context).count { it.type == type }
        val suggestedName = if (existingSameType == 0) profile.shortName else "${profile.shortName} #${existingSameType + 1}"
        val defaultWorkers = prefs.getInt("workers", Runtime.getRuntime().availableProcessors().coerceIn(2, 16))
        val globalStorage = prefs.getString("storage_location", "internal") ?: "internal"
        val globalSpeed = prefs.getLong("speed_limit", 0L)

        return ServerConfig(
            id = "srv_${UUID.randomUUID().toString().take(8)}",
            name = suggestedName,
            port = port,
            type = type,
            filters = setOf("all"),
            workers = defaultWorkers,
            password = "",
            networkScope = "local",
            storageLocation = globalStorage,
            subFolder = "",
            speedLimitBytesPerSec = globalSpeed,
            autoStart = true,
            useTls = profile.defaultTls
        )
    }

    fun sanitizeSubFolder(raw: String): String =
        raw.trim().trim('/', '\\')
            .replace('\\', '/')
            .split('/')
            .map { seg -> seg.replace(Regex("[^a-zA-Z0-9._-]"), "_") }
            .filter { it.isNotBlank() && it != "." && it != ".." }
            .joinToString("/")

    private fun toJson(cfg: ServerConfig): JSONObject = JSONObject().apply {
        put("id", cfg.id)
        put("name", cfg.name)
        put("port", cfg.port)
        put("type", cfg.type)
        put("filters", JSONArray(cfg.filters.toList()))
        put("workers", cfg.workers)
        put("password", cfg.password)
        put("networkScope", cfg.networkScope)
        put("storageLocation", cfg.storageLocation)
        put("subFolder", cfg.subFolder)
        put("speedLimitBytesPerSec", cfg.speedLimitBytesPerSec)
        put("autoStart", cfg.autoStart)
        put("useTls", cfg.useTls)
    }

    private fun fromJson(obj: JSONObject, context: Context): ServerConfig {
        val type = obj.optString("type", "web").takeIf { it in ServerProfiles.VALID_IDS } ?: "web"
        val profile = ServerProfiles.get(type)
        val filtersArr = obj.optJSONArray("filters")
        val filters = if (filtersArr != null && filtersArr.length() > 0) {
            (0 until filtersArr.length()).mapNotNull { filtersArr.optString(it).takeIf { s -> s.isNotBlank() } }.toSet()
        } else setOf("all")
        val defaultWorkers = Runtime.getRuntime().availableProcessors().coerceIn(2, 16)
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val fallbackSpeed = prefs.getLong("speed_limit", 0L)

        return ServerConfig(
            id = obj.optString("id").ifBlank { "srv_${UUID.randomUUID().toString().take(8)}" },
            name = obj.optString("name").ifBlank { profile.shortName },
            port = obj.optInt("port", profile.defaultPort).coerceIn(1024, 65535),
            type = type,
            filters = filters.ifEmpty { setOf("all") },
            workers = obj.optInt("workers", defaultWorkers).coerceIn(2, 32),
            password = obj.optString("password", ""),
            networkScope = obj.optString("networkScope", "local").takeIf { it in setOf("local", "internet") } ?: "local",
            storageLocation = obj.optString("storageLocation", "internal").takeIf { it in setOf("internal", "external") } ?: "internal",
            subFolder = sanitizeSubFolder(obj.optString("subFolder", "")),
            speedLimitBytesPerSec = obj.optLong("speedLimitBytesPerSec", fallbackSpeed),
            autoStart = obj.optBoolean("autoStart", true),
            useTls = if (obj.has("useTls")) obj.optBoolean("useTls", profile.defaultTls) else profile.defaultTls
        )
    }
}
