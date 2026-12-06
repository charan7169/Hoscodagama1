package com.hoscodagama

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.hoscodagama.core.configureAppCheck
import com.hoscodagama.ui.navigation.MedGridAppRoot
import com.hoscodagama.ui.theme.MedGridTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Configure Firebase App Check with launch intent before any UI or Firebase calls
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        setContent {
            MedGridTheme {
                MedGridAppRoot()
            }
        }
    }
}
