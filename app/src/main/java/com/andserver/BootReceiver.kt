package com.andserver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build

/**
 * Receptor de inicialização do sistema Android (Boot Completed).
 * Inicia automaticamente todos os servidores marcados para auto-inicialização quando "autostart_on_boot" estiver ativo.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED || action == "android.intent.action.QUICKBOOT_POWERON") {
            val prefs = context.getSharedPreferences("andserver", Context.MODE_PRIVATE)
            val autostart = prefs.getBoolean("autostart_on_boot", false)
            if (autostart) {
                val serviceIntent = Intent(context, ServerService::class.java).apply {
                    this.action = ServerService.ACTION_START_ALL
                    putExtra(ServerService.EXTRA_AUTOSTART_ONLY, true)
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
