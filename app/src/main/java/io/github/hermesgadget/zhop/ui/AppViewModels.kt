package io.github.hermesgadget.zhop.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.hermesgadget.zhop.AppContainer
import io.github.hermesgadget.zhop.ZhopApplication

@Composable
inline fun <reified T : ViewModel> rememberAppViewModel(
    key: String? = null,
    noinline create: (AppContainer) -> T,
): T {
    val app = LocalContext.current.applicationContext as ZhopApplication
    val factory = remember(app) {
        viewModelFactory {
            initializer { create(app.container) }
        }
    }
    return if (key == null) viewModel(factory = factory) else viewModel(key = key, factory = factory)
}
