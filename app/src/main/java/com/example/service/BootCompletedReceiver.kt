package com.example.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.OllaNodeApp

class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            val app = context.applicationContext as? OllaNodeApp ?: return
            val settings = app.container.settingsStore.current
            if (settings.autoStartOnBoot && settings.serverShouldRun) {
                Log.i("BootCompletedReceiver", "Auto-starting OllamaForegroundService after $action")
                app.container.requestStartServer(context.applicationContext)
            }
        }
    }
}
