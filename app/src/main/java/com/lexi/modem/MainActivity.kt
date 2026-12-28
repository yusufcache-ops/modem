package com.lexi.modem

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.lexi.modem.ui.App
import com.lexi.modem.update.Updater

class MainActivity : ComponentActivity() {
    private lateinit var state: AppState

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        state = AppState(applicationContext)
        setContent { App(state) }
        state.autoLogin()
        Updater.check()
    }

    override fun onDestroy() {
        state.close()
        super.onDestroy()
    }
}
