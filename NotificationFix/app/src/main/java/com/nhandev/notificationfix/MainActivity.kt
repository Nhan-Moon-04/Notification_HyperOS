package com.nhandev.notificationfix

import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.nhandev.notificationfix.ui.theme.NotificationFixTheme
import com.nhandev.notificationfix.viewmodel.AppListViewModel
import rikka.shizuku.Shizuku

class MainActivity : ComponentActivity() {

    private val viewModel: AppListViewModel by viewModels {
        AppListViewModel.Factory(NotificationFixApp.from(this).container)
    }

    private val shizukuPermListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        if (requestCode == 1001 && grantResult == PackageManager.PERMISSION_GRANTED) {
            viewModel.load()
        } else {
            viewModel.refreshQuickState()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        try {
            Shizuku.addRequestPermissionResultListener(shizukuPermListener)
        } catch (_: Exception) {
        }

        setContent {
            val themePref by viewModel.themePreference.collectAsState()
            NotificationFixTheme(themePreference = themePref) {
                AppRootScreen(vm = viewModel)
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        try {
            Shizuku.removeRequestPermissionResultListener(shizukuPermListener)
        } catch (_: Exception) {
        }
    }
}
