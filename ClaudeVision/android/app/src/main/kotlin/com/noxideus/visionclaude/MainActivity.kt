package com.noxideus.visionclaude

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.noxideus.visionclaude.core.ui.theme.VisionClaudeTheme
import com.noxideus.visionclaude.navigation.AppNavHost
import com.noxideus.visionclaude.permission.PermissionHost
import dagger.hilt.android.AndroidEntryPoint

/** Single activity (ARCHITECTURE.md §1). */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            VisionClaudeTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    AppNavHost()
                    PermissionHost()
                }
            }
        }
    }
}
