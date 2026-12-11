package com.voicetwin

import android.os.Bundle
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import com.voicetwin.ui.frameRate
import com.voicetwin.ui.rememberTopFrameRate
import com.voicetwin.ui.VoiceTwinNavHost
import com.voicetwin.ui.theme.VoiceTwinTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The app is always dark: light system-bar icons whatever the system theme.
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        setContent {
            VoiceTwinTheme {
                // The display's top rate (120 Hz on the Moto) for scrolling, screen changes and typing.
                Box(Modifier.fillMaxSize().frameRate(rememberTopFrameRate())) { VoiceTwinNavHost() }
            }
        }
    }
}
