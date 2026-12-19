package com.example.service

import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast

class NotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_COPY_URL) {
            val url = intent.getStringExtra(EXTRA_URL) ?: return
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.setPrimaryClip(ClipData.newPlainText("OllaNode Endpoint", url))
            Toast.makeText(context, "Kopiert: $url", Toast.LENGTH_SHORT).show()
        }
    }

    companion object {
        const val ACTION_COPY_URL = "com.example.action.COPY_URL"
        const val EXTRA_URL = "extra_url"
    }
}
