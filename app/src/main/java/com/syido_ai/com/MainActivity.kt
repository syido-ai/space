package com.syido_ai.com

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.syido_ai.com.ui.pages.navigator.Navigator
import com.syido_ai.com.ui.theme.SpaceTheme

/** Activity只连接主题、生命周期与页面入口 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // 页面通过安全区留白，系统导航栏背景保持透明
        window.isNavigationBarContrastEnforced = false
        setContent {
            SpaceTheme { Navigator() }
        }
    }
}
