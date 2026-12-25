package dev.debank.app

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.debank.app.ui.root.AppRoot
import dev.debank.app.ui.root.AppRootViewModel
import dev.debank.app.ui.theme.DebankTheme

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContent {
            val app = application as App
            val rootVm: AppRootViewModel = viewModel(
                factory = AppRootViewModel.factory(app.container),
            )
            DebankTheme {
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
