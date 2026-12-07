package com.liblib.webui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import com.liblib.webui.data.AppServices
import com.liblib.webui.log.LogStore
import com.liblib.webui.ui.GenerateScreen
import com.liblib.webui.ui.GalleryScreen
import com.liblib.webui.ui.LoginScreen
import com.liblib.webui.ui.LogScreen
import com.liblib.webui.vm.GenerateViewModel

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppServices.init(applicationContext)
        LogStore.i("MainActivity", "启动")
        setContent {
            MaterialTheme {
                Surface { AppRoot() }
            }
        }
    }
}

private enum class Screen { Main, Login, Logs, Gallery }

@Composable
private fun AppRoot() {
    var screen by remember { mutableStateOf(Screen.Main) }
    val vm: GenerateViewModel = viewModel()

    when (screen) {
        Screen.Main -> {
            GenerateScreen(
                onOpenLogin = { screen = Screen.Login },
                onOpenLogs = { screen = Screen.Logs },
                onOpenGallery = { screen = Screen.Gallery },
                vm = vm
            )
        }
        Screen.Login -> {
            BackHandler { screen = Screen.Main }
            LoginScreen(
                onLoggedIn = {
                    vm.onLoginResult()
                    screen = Screen.Main
                },
                onBack = { screen = Screen.Main }
            )
        }
        Screen.Logs -> {
            BackHandler { screen = Screen.Main }
            LogScreen(onBack = { screen = Screen.Main })
        }
        Screen.Gallery -> {
            BackHandler { screen = Screen.Main }
            GalleryScreen(
                onBack = { screen = Screen.Main },
                onParamsLoaded = { screen = Screen.Main },
                vm = vm
            )
        }
    }
}
