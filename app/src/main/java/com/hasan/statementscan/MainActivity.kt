package com.hasan.statementscan

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import com.hasan.statementscan.ui.AppTheme
import com.hasan.statementscan.ui.CameraScreen
import com.hasan.statementscan.ui.ErrorDialog
import com.hasan.statementscan.ui.HistoryScreen
import com.hasan.statementscan.ui.HomeScreen
import com.hasan.statementscan.ui.MainViewModel
import com.hasan.statementscan.ui.ProcessingOverlay
import com.hasan.statementscan.ui.ResultScreen
import com.hasan.statementscan.ui.ScanSource
import com.hasan.statementscan.ui.Screen
import com.hasan.statementscan.ui.SettingsScreen

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { AppTheme { AppRoot(vm) } }
    }
}

@Composable
private fun AppRoot(vm: MainViewModel) {
    val screen by vm.screen.collectAsState()
    val processing by vm.processing.collectAsState()
    val error by vm.error.collectAsState()

    BackHandler(enabled = screen != Screen.Home && !processing.running) { vm.back() }

    Box(Modifier) {
        when (screen) {
            Screen.Home -> HomeScreen(vm)
            Screen.Camera -> CameraScreen(
                onCaptured = { uri -> vm.go(Screen.Home); vm.startScan(ScanSource.Images(listOf(uri))) },
                onClose = { vm.back() }
            )
            Screen.Result -> ResultScreen(vm)
            Screen.History -> HistoryScreen(vm)
            Screen.Settings -> SettingsScreen(vm)
        }
        if (processing.running) ProcessingOverlay(processing, onCancel = vm::cancelScan)
        error?.let { ErrorDialog(it, onDismiss = vm::dismissError) }
    }
}
