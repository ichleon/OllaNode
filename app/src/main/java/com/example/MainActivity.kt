package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.example.ui.OllaNodeAppRoot
import com.example.ui.OllaNodeViewModel
import com.example.ui.theme.OllaNodeTheme

class MainActivity : ComponentActivity() {
    private val viewModel: OllaNodeViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            OllaNodeTheme {
                OllaNodeAppRoot(viewModel = viewModel)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Re-sync battery optimization status, Wi-Fi IP, and RAM whenever user returns to app.
        viewModel.refreshSystemStatus()
    }
}
