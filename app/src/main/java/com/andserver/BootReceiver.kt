package com.andserver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build

/**
 * Receptor de inicialização do sistema Android (Boot Completed).
 * Inicia automaticamente o serviço do servidor se a opção "autostart_on_boot" estiver ativada nas preferências.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED || action == "android.intent.action.QUICKBOOT_POWERON") {
            val prefs = context.getSharedPreferences("andserver", Context.MODE_PRIVATE)
            val autostart = prefs.getBoolean("autostart_on_boot", false)
            if (autostart) {
                val serviceIntent = Intent(context, ServerService::class.java).apply {
                    this.action = ServerService.ACTION_START
                    putExtra(ServerService.EXTRA_PORT, prefs.getInt("port", ServerService.DEFAULT_TLS_PORT))
                    putExtra(ServerService.EXTRA_TYPE, prefs.getString("type", "web") ?: "web")
                    putExtra(ServerService.EXTRA_WORKERS, prefs.getInt("workers", 8))
                    putExtra(ServerService.EXTRA_PASSWORD, prefs.getString("password", "").orEmpty())
                    putExtra(ServerService.EXTRA_NETWORK_SCOPE, prefs.getString("network_scope", "local") ?: "local")
                    putExtra(ServerService.EXTRA_STORAGE_LOCATION, prefs.getString("storage_location", "internal") ?: "internal")
                }
                if (Build.VERSION.SDK_INT >= 26) {
                    context.startForegroundService(serviceIntent)
                } else {
                    context.startService(serviceIntent)
                }
            }
        }
    }
}
