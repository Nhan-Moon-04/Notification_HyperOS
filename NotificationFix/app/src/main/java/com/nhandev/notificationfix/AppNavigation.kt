package com.nhandev.notificationfix

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.nhandev.notificationfix.ui.screens.AppListScreen
import com.nhandev.notificationfix.ui.screens.HomeScreen
import com.nhandev.notificationfix.ui.screens.LogScreen
import com.nhandev.notificationfix.ui.screens.SettingsScreen
import com.nhandev.notificationfix.ui.theme.LocalAppColors
import com.nhandev.notificationfix.viewmodel.AppListViewModel

enum class AppDestination(val label: String, val icon: ImageVector) {
    HOME("Tổng quan", Icons.Rounded.Shield),
    APPS("Ứng dụng", Icons.Rounded.Apps),
    SETTINGS("Cài đặt", Icons.Rounded.Tune),
    LOGS("Nhật ký", Icons.Rounded.History),
}

@Composable
fun AppRootScreen(vm: AppListViewModel) {
    val state by vm.uiState.collectAsState()
    val colors = LocalAppColors.current
    var currentTab by remember { mutableStateOf(AppDestination.HOME) }
    val snackbarHostState = remember { SnackbarHostState() }

    BackHandler(enabled = currentTab != AppDestination.HOME) {
        currentTab = AppDestination.HOME
    }

    // Refresh privilege / WRITE_SETTINGS whenever returning from system settings or Shizuku
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                vm.refreshQuickState()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Show clean non-blocking snackbar feedback on action completion
    LaunchedEffect(state.bannerMessage) {
        val msg = state.bannerMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(
            message = msg,
            duration = SnackbarDuration.Short,
        )
        vm.dismissBanner()
    }

    if (state.isFixing) {
        FixProgressModal(
            progress = state.fixProgress,
            statusMessage = state.fixCurrentApp,
        )
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.canvas),
    ) {
        val isTablet = maxWidth >= 600.dp

        if (isTablet) {
            // Lenovo Tablet / Landscape adaptive NavigationRail layout
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
            ) {
                NavigationRail(
                    containerColor = colors.card,
                    contentColor = colors.textPrimary,
                ) {
                    Spacer(Modifier.height(12.dp))
                    AppDestination.entries.forEach { dest ->
                        val selected = currentTab == dest
                        NavigationRailItem(
                            selected = selected,
                            onClick = { currentTab = dest },
                            icon = { Icon(dest.icon, contentDescription = dest.label) },
                            label = { Text(dest.label, fontSize = 11.5.sp) },
                            colors = NavigationRailItemDefaults.colors(
                                selectedIconColor = colors.primary,
                                selectedTextColor = colors.primary,
                                indicatorColor = colors.primarySoft,
                                unselectedIconColor = colors.textMuted,
                                unselectedTextColor = colors.textSecondary,
                            ),
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(colors.canvas),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .widthIn(max = 980.dp)
                            .fillMaxWidth()
                            .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)),
                    ) {
                        DestinationContent(
                            currentTab = currentTab,
                            vm = vm,
                            isTablet = true,
                            onNavigateToApps = { preset ->
                                if (preset != null) vm.selectPreset(preset) else vm.showAllInstalledApps(false)
                                currentTab = AppDestination.APPS
                            },
                            onNavigateToSettings = { currentTab = AppDestination.SETTINGS },
                        )
                        SnackbarHost(
                            hostState = snackbarHostState,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(16.dp),
                        )
                    }
                }
            }
        } else {
            // Phone clean bottom NavigationBar layout
            Scaffold(
                containerColor = colors.canvas,
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                bottomBar = {
                    Surface(
                        color = colors.card,
                        border = BorderStroke(0.5.dp, colors.border),
                    ) {
                        NavigationBar(
                            containerColor = colors.card,
                            tonalElevation = 0.dp,
                        ) {
                            AppDestination.entries.forEach { dest ->
                                val selected = currentTab == dest
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { currentTab = dest },
                                    icon = { Icon(dest.icon, contentDescription = dest.label) },
                                    label = {
                                        Text(
                                            text = dest.label,
                                            fontSize = 11.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        )
                                    },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = colors.primary,
                                        selectedTextColor = colors.primary,
                                        indicatorColor = colors.primarySoft,
                                        unselectedIconColor = colors.textMuted,
                                        unselectedTextColor = colors.textSecondary,
                                    ),
                                )
                            }
                        }
                    }
                },
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                ) {
                    DestinationContent(
                        currentTab = currentTab,
                        vm = vm,
                        isTablet = false,
                        onNavigateToApps = { preset ->
                            if (preset != null) vm.selectPreset(preset) else vm.showAllInstalledApps(false)
                            currentTab = AppDestination.APPS
                        },
                        onNavigateToSettings = { currentTab = AppDestination.SETTINGS },
                    )
                }
            }
        }
    }
}

@Composable
private fun DestinationContent(
    currentTab: AppDestination,
    vm: AppListViewModel,
    isTablet: Boolean,
    onNavigateToApps: (com.nhandev.notificationfix.domain.model.AppPreset?) -> Unit,
    onNavigateToSettings: () -> Unit,
) {
    when (currentTab) {
        AppDestination.HOME -> HomeScreen(
            vm = vm,
            isTablet = isTablet,
            onNavigateToApps = onNavigateToApps,
            onNavigateToSettings = onNavigateToSettings,
        )
        AppDestination.APPS -> AppListScreen(vm = vm, isTablet = isTablet)
        AppDestination.SETTINGS -> SettingsScreen(vm = vm, isTablet = isTablet)
        AppDestination.LOGS -> LogScreen(vm = vm, isTablet = isTablet)
    }
}

@Composable
private fun FixProgressModal(
    progress: Float,
    statusMessage: String,
) {
    val colors = LocalAppColors.current
    val pct = (progress.coerceIn(0f, 1f) * 100).toInt()
    val animated by animateFloatAsState(
        targetValue = progress.coerceIn(0.05f, 1f),
        animationSpec = tween(260),
        label = "fix_progress",
    )

    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        containerColor = colors.card,
        shape = RoundedCornerShape(22.dp),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.primarySoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Bolt, null, tint = colors.primary, modifier = Modifier.size(22.dp))
                }
                Column {
                    Text("Đang tối ưu hệ thống", style = MaterialTheme.typography.titleLarge, color = colors.textPrimary)
                    Text("$pct% hoàn thành", style = MaterialTheme.typography.labelMedium, color = colors.primary)
                }
            }
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = statusMessage.ifBlank { "Đang xử lý..." },
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary,
                )
                Spacer(Modifier.height(14.dp))
                LinearProgressIndicator(
                    progress = { animated },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    color = colors.primary,
                    trackColor = colors.cardSubtle,
                    strokeCap = StrokeCap.Round,
                )
            }
        },
        confirmButton = {},
    )
}
