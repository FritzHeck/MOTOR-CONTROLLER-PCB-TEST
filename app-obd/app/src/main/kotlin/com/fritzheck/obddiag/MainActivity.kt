package com.fritzheck.obddiag

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.fritzheck.obddiag.ui.ObdApp
import com.fritzheck.obddiag.ui.theme.ObdTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ObdTheme {
                ObdApp()
            }
        }
    }
}
