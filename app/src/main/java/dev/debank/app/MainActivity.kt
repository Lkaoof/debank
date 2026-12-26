package dev.debank.app

import android.graphics.Color
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.core.view.WindowCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.debank.app.ui.root.AppRoot
import dev.debank.app.ui.root.AppRootViewModel
import dev.debank.app.ui.theme.DebankTheme

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val activityWindow = window
        setContent {
            val app = application as App
            val rootVm: AppRootViewModel = viewModel(
                factory = AppRootViewModel.factory(app.container),
            )
            val state by rootVm.state.collectAsStateWithLifecycle()
            DebankTheme(themeMode = state.preferences.themeMode) {
                val darkTheme = DebankTheme.isDark
                SideEffect {
                    val controller = WindowCompat.getInsetsController(
                        activityWindow,
                        activityWindow.decorView,
                    )
                    controller.isAppearanceLightStatusBars = !darkTheme
                    controller.isAppearanceLightNavigationBars = !darkTheme
                }
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    AppRoot(
                        container = app.container,
                        viewModel = rootVm,
                    )
                }
            }
        }
    }
}
