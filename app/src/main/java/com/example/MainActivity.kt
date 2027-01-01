package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.example.engine.configureAppCheck
import com.example.service.ModelDownloadForegroundService
import com.example.ui.OllaNodeAppRoot
import com.example.ui.OllaNodeViewModel
import com.example.ui.OllaTab
import com.example.ui.theme.OllaNodeTheme

class MainActivity : ComponentActivity() {
    private val viewModel: OllaNodeViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureAppCheck(this, intent)
        enableEdgeToEdge()
        handleNavigationIntent(intent)
        setContent {
            OllaNodeTheme {
                OllaNodeAppRoot(viewModel = viewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNavigationIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        // Re-sync battery optimization status, Wi-Fi IP, and RAM whenever user returns to app.
        viewModel.refreshSystemStatus()
    }

    private fun handleNavigationIntent(intent: Intent?) {
        if (intent?.getStringExtra(ModelDownloadForegroundService.EXTRA_OPEN_TAB) == ModelDownloadForegroundService.TAB_MODELS) {
            viewModel.requestOpenTab(OllaTab.MODELS)
        }
    }
}
