package com.cinebook.mobile

import android.os.Bundle
import android.os.Build
import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import java.net.URI
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.luminance
import androidx.compose.material3.MaterialTheme
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cinebook.mobile.data.local.ThemeMode
import com.cinebook.mobile.navigation.CineBookShell
import com.cinebook.mobile.ui.theme.CineBookTheme

class MainActivity : ComponentActivity() {
    private val requestLocalAccess = registerForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (!allowed) Toast.makeText(this,
            "Local server unavailable. Allow Nearby devices in app settings to connect.",
            Toast.LENGTH_LONG).show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as CineBookApplication).container
        if (savedInstanceState == null && BuildConfig.DEBUG && Build.VERSION.SDK_INT >= 37) {
            val endpoint = container.apiBaseUrl?.let { URI(it) }
            val host = endpoint?.host.orEmpty()
            val localDebugServer = host == "10.0.2.2" || host.endsWith(".local") ||
                (endpoint?.scheme == "http" && host !in setOf("localhost", "127.0.0.1", "[::1]"))
            if (localDebugServer && checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) != PackageManager.PERMISSION_GRANTED) {
                requestLocalAccess.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
            }
        }
        setContent {
            val mode by container.preferences.theme.collectAsStateWithLifecycle(ThemeMode.Dark)
            CineBookTheme(mode) {
                val light = MaterialTheme.colorScheme.background.luminance() > 0.5f
                SideEffect {
                    WindowCompat.getInsetsController(window, window.decorView).apply {
                        isAppearanceLightStatusBars = light
                        isAppearanceLightNavigationBars = light
                    }
                }
                CineBookShell(container, mode)
            }
        }
    }
}
