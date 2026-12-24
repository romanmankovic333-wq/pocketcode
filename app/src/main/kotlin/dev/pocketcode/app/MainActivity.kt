package dev.pocketcode.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dev.pocketcode.app.ui.AppNav
import dev.pocketcode.app.ui.theme.PocketCodeTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as PocketCodeApp).container
        setContent {
            PocketCodeTheme {
                AppNav(container = container)
            }
        }
    }
}
