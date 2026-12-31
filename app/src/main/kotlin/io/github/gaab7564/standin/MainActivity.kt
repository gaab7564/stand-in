package io.github.gaab7564.standin

import android.content.Intent
import android.os.Bundle
import android.provider.Settings as SystemSettings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.core.net.toUri
import io.github.gaab7564.standin.ui.ControlPanel
import io.github.gaab7564.standin.ui.StandInTheme

class MainActivity : ComponentActivity() {
    private val store
        get() = (application as StandInApp).store

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            StandInTheme(store) {
                Surface(Modifier.fillMaxSize()) {
                    ControlPanel(
                        store,
                        Modifier.safeDrawingPadding(),
                        onOpenWindow = ::openFloatingWindow,
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        store.refreshScope()
    }

    private fun openFloatingWindow() {
        if (SystemSettings.canDrawOverlays(this)) {
            startForegroundService(Intent(this, FloatingWindowService::class.java))
            moveTaskToBack(true)
        } else {
            startActivity(
                Intent(
                    SystemSettings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    "package:$packageName".toUri(),
                )
            )
        }
    }
}
