package com.opentunes.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.opentunes.app.ui.MainScreen
import com.opentunes.app.ui.theme.DisplayRefreshController

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DisplayRefreshController.applyOptimalRefreshRate(this)
        enableEdgeToEdge()
        setContent {
            MainScreen()
        }
    }

    override fun onResume() {
        super.onResume()
        DisplayRefreshController.applyOptimalRefreshRate(this)
    }
}
