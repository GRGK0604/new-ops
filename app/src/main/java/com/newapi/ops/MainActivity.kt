package com.newapi.ops

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.newapi.ops.ui.nav.AppShell
import com.newapi.ops.ui.theme.NewApiTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as App).container
        setContent {
            val themeMode by container.uiPreferences.themeMode.collectAsStateWithLifecycle()
            NewApiTheme(themeMode = themeMode) {
                AppShell(container = container)
            }
        }
    }
}
