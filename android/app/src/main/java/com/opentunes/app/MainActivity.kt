package com.opentunes.app

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.opentunes.app.ui.MainScreen
import com.opentunes.app.ui.theme.DisplayRefreshController

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DisplayRefreshController.applyOptimalRefreshRate(this)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        setContent {
            MainScreen()
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            // Clear the pre-API 31 launch_background drawable so it cannot leak during IME resize or transitions.
            window.setBackgroundDrawable(ColorDrawable(Color.BLACK))
        }
    }

    override fun onResume() {
        super.onResume()
        DisplayRefreshController.applyOptimalRefreshRate(this)
    }
}
