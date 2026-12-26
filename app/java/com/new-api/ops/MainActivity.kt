package com.newapi.ops

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.newapi.ops.ui.components.dismissKeyboardOnBlankTap
import com.newapi.ops.ui.nav.AppShell
import com.newapi.ops.ui.theme.NewOpsTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as App).container
        setContent {
            val themeMode by container.uiPreferences.themeMode.collectAsStateWithLifecycle()
            val themeColor by container.uiPreferences.themeColor.collectAsStateWithLifecycle()
            val dynamicColor by container.uiPreferences.dynamicColor.collectAsStateWithLifecycle()
            val amoledDark by container.uiPreferences.amoledDark.collectAsStateWithLifecycle()
            NewOpsTheme(
                themeMode = themeMode,
                themeColor = themeColor,
                dynamicColor = dynamicColor,
                amoledDark = amoledDark,
            ) {
                // 点空白处收起输入法，全应用一处（底部弹层在自己的窗口里，由 AppBottomSheet 另挂一份）。
                Box(
                    modifier = Modifier.fillMaxSize().dismissKeyboardOnBlankTap(),
                    // 和直接放在 setContent 里一样，外壳拿到的是整窗的固定尺寸。
                    propagateMinConstraints = true,
                ) {
                    AppShell(container = container)
                }
            }
        }
    }
}
