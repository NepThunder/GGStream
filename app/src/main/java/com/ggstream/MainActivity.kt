package com.ggstream

import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import com.ggstream.ui.screen.CreateLivestreamScreen
import com.ggstream.ui.screen.LiveStreamScreen
import com.ggstream.ui.viewmodel.LiveStreamViewModel
import com.ggstream.ui.viewmodel.LiveStreamViewModelFactory
import com.ggstream.ui.viewmodel.LivestreamSetupViewModel
import com.ggstream.ui.viewmodel.LivestreamSetupViewModelFactory
import com.ggstream.ui.viewmodel.MainEvent
import com.ggstream.ui.viewmodel.MainViewModel
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val mainViewModel: MainViewModel by viewModels()
    private val liveStreamViewModel: LiveStreamViewModel by viewModels {
        LiveStreamViewModelFactory(application, mainViewModel)
    }
    private val setupViewModel: LivestreamSetupViewModel by viewModels {
        LivestreamSetupViewModelFactory(application, mainViewModel)
    }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { mainViewModel.checkPermissions() }

    private val screenCaptureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        mainViewModel.onScreenCaptureResult(result.resultCode, result.data)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Diagnostics disabled 2026-12-01 (main-thread overhead check).
        // Uncomment to re-enable the always-on crash/ANR reporter.
        // Diagnostics.init(this)
        lifecycleScope.launch {
            mainViewModel.events.collect { event ->
                when (event) {
                    MainEvent.RequestScreenCapture -> {
                        val manager = getSystemService(
                            Context.MEDIA_PROJECTION_SERVICE
                        ) as MediaProjectionManager
                        screenCaptureLauncher.launch(manager.createScreenCaptureIntent())
                    }
                    is MainEvent.RequestPermissions -> {
                        permissionLauncher.launch(event.permissions.toTypedArray())
                    }
                    is MainEvent.LaunchWebAuth -> {
                        CustomTabsIntent.Builder().build()
                            .launchUrl(this@MainActivity, event.uri)
                    }
                    is MainEvent.OpenLegalPage -> {
                        CustomTabsIntent.Builder().build()
                            .launchUrl(
                                this@MainActivity,
                                Uri.parse("https://ggstream.netlify.app${event.path}")
                            )
                    }
                    MainEvent.OpenOverlaySettings -> {
                        val intent = Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:$packageName")
                        )
                        startActivity(intent)
                    }
                    MainEvent.OpenBatterySettings -> {
                        try {
                            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                data = Uri.parse("package:$packageName")
                            }
                            startActivity(intent)
                        } catch (_: Exception) {
                            try {
                                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                            } catch (_: Exception) {
                            }
                        }
                    }
                }
            }
        }
        mainViewModel.initialize(intent)
        setContent {
            MaterialTheme(colorScheme = AppColors) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = Bg
                ) {
                    val mainUi by mainViewModel.uiState.collectAsState()
                    if (mainUi.showLivestreamSetup) {
                        CreateLivestreamScreen(
                            mainViewModel = mainViewModel,
                            viewModel = setupViewModel
                        )
                    } else {
                        LiveStreamScreen(
                            mainViewModel = mainViewModel,
                            liveViewModel = liveStreamViewModel
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        mainViewModel.handleOAuthRedirect(intent)
    }

    override fun onResume() {
        super.onResume()
        mainViewModel.onResume()
    }

    override fun onPause() {
        mainViewModel.onPause()
        super.onPause()
    }
}
