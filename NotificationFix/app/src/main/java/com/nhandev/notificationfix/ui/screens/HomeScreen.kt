package com.nhandev.notificationfix.ui.screens

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.nhandev.notificationfix.domain.OemSettingsNavigator
import com.nhandev.notificationfix.domain.SleepTimerManager
import com.nhandev.notificationfix.domain.SleepTimerState
import com.nhandev.notificationfix.domain.model.ALL_PRESETS
import com.nhandev.notificationfix.domain.model.AppPreset
import com.nhandev.notificationfix.domain.model.PrivilegeMode
import com.nhandev.notificationfix.domain.model.ThemePreference
import com.nhandev.notificationfix.domain.model.WatchdogProfile
import com.nhandev.notificationfix.ui.SleepTimerPopupActivity
import com.nhandev.notificationfix.ui.components.AppIconImage
import com.nhandev.notificationfix.ui.components.SectionCard
import com.nhandev.notificationfix.ui.components.StatusPill
import com.nhandev.notificationfix.ui.components.ThemeCycleButton
import com.nhandev.notificationfix.ui.theme.LocalAppColors
import com.nhandev.notificationfix.viewmodel.AppListUiState
import com.nhandev.notificationfix.viewmodel.AppListViewModel
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HomeScreen(
    vm: AppListViewModel,
    isTablet: Boolean,
    onNavigateToApps: (AppPreset?) -> Unit,
    onNavigateToSettings: () -> Unit,
) {
    val state by vm.uiState.collectAsState()
    val themePref by vm.themePreference.collectAsState()
    val watchdogProfile by vm.watchdogProfile.collectAsState()
    val sleepTimerState by vm.sleepTimerState.collectAsState()
    val colors = LocalAppColors.current
    val context = LocalContext.current

    val fixedCount = state.statusMap.values.count { it.isFullyFixed }
    val totalCount = state.allApps.size

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.canvas),
        contentPadding = PaddingValues(
            start = if (isTablet) 24.dp else 16.dp,
            end = if (isTablet) 24.dp else 16.dp,
            top = 12.dp,
            bottom = 28.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // ── Top Header Row
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "NotificationFix",
                        style = MaterialTheme.typography.headlineMedium,
                        color = colors.textPrimary,
                    )
                    val subtitle = buildString {
                        val p = state.deviceProfile
                        if (p != null) {
                            append(p.displayName)
                            if (p.osVersionLabel.isNotBlank()) {
                                append(" · ")
                                append(p.osVersionLabel)
                            }
                        } else {
                            append("Đang nhận diện thiết bị...")
                        }
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemeCycleButton(
                        current = themePref,
                        onSelect = { vm.setThemePreference(it) },
                    )
                    IconButton(
                        onClick = { vm.load() },
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.cardSubtle),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Làm mới",
                            tint = colors.textPrimary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }

        // ── Privilege Alert Banner (only shown when neither Shizuku nor Root is connected)
        if (state.privilegeMode == PrivilegeMode.NONE) {
            item {
                SectionCard(
                    containerColor = colors.warnSoft,
                    borderColor = colors.warn.copy(alpha = 0.45f),
                ) {
                    Row(verticalAlignment = Alignment.Top) {
                        Icon(
                            imageVector = Icons.Rounded.Key,
                            contentDescription = null,
                            tint = colors.warn,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (state.hasWriteSettingsPermission && state.isWatcherRunning)
                                    "Đang ở Chế độ App Ngân hàng"
                                else
                                    "Cần kết nối Shizuku để áp dụng fix sâu",
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.textPrimary,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = if (state.hasWriteSettingsPermission && state.isWatcherRunning)
                                    "Dịch vụ nền vẫn đang tự bảo vệ MILLET bình thường khi tắt Developer Options. Chỉ cần bật lại Shizuku khi muốn thêm app mới."
                                else
                                    "Khởi động Shizuku qua Gỡ lỗi không dây (chỉ cần 1 lần), sau đó bạn có thể tắt Tùy chọn nhà phát triển để dùng app ngân hàng.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.textSecondary,
                            )
                            Spacer(Modifier.height(12.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = { vm.requestShizukuPermission() },
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = colors.primary),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                ) {
                                    Text("Cấp quyền Shizuku", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                }
                                OutlinedButton(
                                    onClick = { OemSettingsNavigator.openShizukuApp(context) },
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, colors.warn.copy(alpha = 0.6f)),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                ) {
                                    Text("Mở Shizuku", fontSize = 13.sp, color = colors.textPrimary)
                                }
                            }
                        }
                    }
                }
            }
        }

        // ── Hero Shield Card (Primary Focus Element)
        item {
            HeroProtectionCard(
                state = state,
                fixedCount = fixedCount,
                totalCount = totalCount,
                watchdogProfile = watchdogProfile,
                onOptimizeAll = { vm.autoOptimizeForDevice() },
            )
        }

        // ── Core Protection Modules (2-col grid on Lenovo Tablets, clean stack on phones)
        item {
            if (isTablet) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    ZaloProtectionCard(
                        state = state,
                        onFixZalo = { vm.fixZaloVoIP() },
                        modifier = Modifier.weight(1f),
                    )
                    MicroGProtectionCard(
                        state = state,
                        onProtectMicroG = { vm.protectMicroGAndFcm() },
                        onPingNow = { vm.pingConnectionsNow() },
                        modifier = Modifier.weight(1f),
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    ZaloProtectionCard(
                        state = state,
                        onFixZalo = { vm.fixZaloVoIP() },
                    )
                    MicroGProtectionCard(
                        state = state,
                        onProtectMicroG = { vm.protectMicroGAndFcm() },
                        onPingNow = { vm.pingConnectionsNow() },
                    )
                }
            }
        }

        // ── Background Guardian & Battery Mode Card
        item {
            GuardianAndBatteryCard(
                state = state,
                watchdogProfile = watchdogProfile,
                onToggleWatcher = { vm.toggleWatcherService(it) },
                onEnableImmunity = { vm.enableSelfImmunityAndBankMode() },
                onOpenSettings = onNavigateToSettings,
            )
        }

        // ── Sleep Timer, Quick Settings Toggle & Dynamic Island Card
        item {
            SleepTimerHomeCard(
                timerState = sleepTimerState,
                onOpenPopup = {
                    context.startActivity(
                        Intent(context, SleepTimerPopupActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                        }
                    )
                },
                onAddQuickTile = {
                    OemSettingsNavigator.requestAddSleepTile(context) { feedback ->
                        vm.showInfoBanner(feedback)
                    }
                },
                onAddFiveMinutes = { vm.addSleepMinutes(5) },
                onCancelTimer = { vm.cancelSleepTimer() },
                onOpenOverlaySettings = { OemSettingsNavigator.openOverlayPermission(context) },
            )
        }

        // ── Quick Presets
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Nhóm ứng dụng ưu tiên",
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.textPrimary,
                    )
                    Text(
                        text = "Xem tất cả",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.primary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onNavigateToApps(null) }
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                    )
                }

                val rows = ALL_PRESETS.chunked(if (isTablet) 4 else 2)
                rows.forEach { rowPresets ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        rowPresets.forEach { preset ->
                            PresetQuickTile(
                                preset = preset,
                                onClick = { onNavigateToApps(preset) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroProtectionCard(
    state: AppListUiState,
    fixedCount: Int,
    totalCount: Int,
    watchdogProfile: WatchdogProfile,
    onOptimizeAll: () -> Unit,
) {
    val colors = LocalAppColors.current
    val profile = state.deviceProfile
    val isHealthy = state.health.isGmsOrMicroGProtected &&
        (!state.health.isZaloInstalled || state.health.isZaloProtected) &&
        state.isWatcherRunning

    val gradient = if (colors.isDark) {
        Brush.linearGradient(listOf(Color(0xFF152950), Color(0xFF1D4ED8)))
    } else {
        Brush.linearGradient(listOf(Color(0xFF0E49B5), Color(0xFF1A6BFF)))
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = Color.Transparent,
        tonalElevation = 0.dp,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(gradient)
                .padding(20.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(46.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.White.withAlpha(0.18f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (isHealthy) Icons.Rounded.VerifiedUser else Icons.Rounded.Shield,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(26.dp),
                            )
                        }
                        Column {
                            Text(
                                text = if (isHealthy) "Kết nối đang được bảo vệ" else "Sẵn sàng tối ưu thiết bị",
                                color = Color.White,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = profile?.badgeLabel ?: "Đang quét cấu hình...",
                                color = Color.White.withAlpha(0.84f),
                                fontSize = 12.5.sp,
                            )
                        }
                    }

                    val privText = when (state.privilegeMode) {
                        PrivilegeMode.SHIZUKU -> "Shizuku"
                        PrivilegeMode.ROOT -> "Root"
                        PrivilegeMode.NONE -> "Chế độ cơ bản"
                    }
                    StatusPill(
                        text = privText,
                        tint = Color.White,
                        background = Color.White.withAlpha(0.20f),
                    )
                }

                // Compact live metrics strip inside Hero
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.Black.withAlpha(0.16f))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    HeroMetric(
                        label = "Ứng dụng",
                        value = if (totalCount > 0) "$fixedCount/$totalCount" else "—",
                    )
                    HeroMetric(
                        label = "Mạng hiện tại",
                        value = state.health.activeNetworkLabel,
                    )
                    HeroMetric(
                        label = "Pin chạy ngầm",
                        value = "${watchdogProfile.intervalMinutes}p · Sự kiện",
                    )
                }

                Button(
                    onClick = onOptimizeAll,
                    enabled = !state.isFixing,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.White,
                        contentColor = Color(0xFF0E49B5),
                        disabledContainerColor = Color.White.withAlpha(0.65f),
                    ),
                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp),
                ) {
                    if (state.isBusyCard == "optimize") {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.2.dp,
                            color = Color(0xFF0E49B5),
                        )
                        Spacer(Modifier.width(10.dp))
                        Text("Đang tối ưu 8 lớp...", fontWeight = FontWeight.Bold, fontSize = 14.5.sp)
                    } else {
                        Icon(Icons.Rounded.Bolt, null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "Tối ưu toàn diện cho ${profile?.displayName ?: "máy này"}",
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroMetric(label: String, value: String) {
    Column {
        Text(
            text = label,
            color = Color.White.withAlpha(0.72f),
            fontSize = 11.sp,
        )
        Text(
            text = value,
            color = Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
        )
    }
}

@Composable
private fun ZaloProtectionCard(
    state: AppListUiState,
    onFixZalo: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAppColors.current
    val health = state.health
    val busy = state.isBusyCard == "zalo"

    SectionCard(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f),
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.infoSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Call,
                        contentDescription = null,
                        tint = colors.info,
                        modifier = Modifier.size(21.dp),
                    )
                }
                Column {
                    Text(
                        text = "Zalo Cuộc gọi & Tin nhắn",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary,
                    )
                    Text(
                        text = when {
                            !health.isZaloInstalled -> "Chưa cài Zalo trên thiết bị"
                            health.isZaloAlive -> "Tiến trình Zalo đang hoạt động"
                            else -> "Tiến trình nền cần giữ sống"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        fontSize = 12.sp,
                        color = colors.textSecondary,
                    )
                }
            }
            StatusPill(
                text = when {
                    !health.isZaloInstalled -> "Chưa cài"
                    health.isZaloCallReady -> "Sẵn sàng"
                    health.isZaloProtected -> "Đã bảo vệ"
                    else -> "Cần tối ưu"
                },
                tint = when {
                    !health.isZaloInstalled -> colors.textMuted
                    health.isZaloCallReady || health.isZaloProtected -> colors.ok
                    else -> colors.warn
                },
                background = when {
                    !health.isZaloInstalled -> colors.cardSubtle
                    health.isZaloCallReady || health.isZaloProtected -> colors.okSoft
                    else -> colors.warnSoft
                },
            )
        }

        Spacer(Modifier.height(10.dp))
        Text(
            text = "Mở Full-Screen Call (HyperOS 4 / Android 15+), quyền khởi chạy nền 10021, cửa sổ nổi và mạng nền TCP để không lỡ cuộc gọi khi tắt màn hình.",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.textSecondary,
        )
        Spacer(Modifier.height(12.dp))

        FilledTonalButton(
            onClick = onFixZalo,
            enabled = health.isZaloInstalled && !busy && !state.isFixing,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.filledTonalButtonColors(
                containerColor = colors.infoSoft,
                contentColor = colors.info,
            ),
        ) {
            if (busy) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = colors.info)
                Spacer(Modifier.width(8.dp))
                Text("Đang bảo vệ Zalo...")
            } else {
                Icon(Icons.Rounded.NotificationsActive, null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (health.isZaloCallReady) "Cập nhật lại bảo vệ Zalo" else "Tối ưu cuộc gọi & tin nhắn Zalo",
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp,
                )
            }
        }
    }
}

@Composable
private fun MicroGProtectionCard(
    state: AppListUiState,
    onProtectMicroG: () -> Unit,
    onPingNow: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAppColors.current
    val health = state.health
    val busyMicroG = state.isBusyCard == "microg"
    val busyPing = state.isBusyCard == "ping"
    val hasMicroG = health.installedMicroGPackages.any {
        it.contains("microg") || it.contains("mgoogle") || it.contains("revanced")
    }

    SectionCard(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f),
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.primarySoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CloudDone,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(21.dp),
                    )
                }
                Column {
                    Text(
                        text = if (hasMicroG) "microG & Google FCM" else "Google FCM Core",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary,
                    )
                    Text(
                        text = "Phát hiện ${health.installedMicroGPackages.size} dịch vụ push trên máy",
                        style = MaterialTheme.typography.bodyMedium,
                        fontSize = 12.sp,
                        color = colors.textSecondary,
                    )
                }
            }
            StatusPill(
                text = when {
                    health.isGmsOrMicroGProtected && health.isMicroGAlive -> "Đang online"
                    health.isGmsOrMicroGProtected -> "Đã bảo vệ"
                    else -> "Cần bảo vệ"
                },
                tint = if (health.isGmsOrMicroGProtected) colors.ok else colors.warn,
                background = if (health.isGmsOrMicroGProtected) colors.okSoft else colors.warnSoft,
            )
        }

        Spacer(Modifier.height(10.dp))
        Text(
            text = "Tự động bảo vệ ReVanced microG, Vanced microG, GMS & GSF khỏi đóng băng; tự nối lại socket MCS khi chuyển Wi-Fi / 4G.",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.textSecondary,
        )
        Spacer(Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilledTonalButton(
                onClick = onProtectMicroG,
                enabled = !busyMicroG && !state.isFixing,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = colors.primarySoft,
                    contentColor = colors.primary,
                ),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
            ) {
                if (busyMicroG) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                    Text("Bảo vệ microG", fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp)
                }
            }
            OutlinedButton(
                onClick = onPingNow,
                enabled = !busyPing && !state.isFixing,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, colors.border),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
            ) {
                if (busyPing) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Rounded.Sync, null, modifier = Modifier.size(15.dp), tint = colors.textPrimary)
                    Spacer(Modifier.width(4.dp))
                    Text("Nối lại ngay", fontSize = 12.5.sp, color = colors.textPrimary)
                }
            }
        }
    }
}

@Composable
private fun GuardianAndBatteryCard(
    state: AppListUiState,
    watchdogProfile: WatchdogProfile,
    onToggleWatcher: (Boolean) -> Unit,
    onEnableImmunity: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val colors = LocalAppColors.current
    val busy = state.isBusyCard == "immunity"
    val lastCheckText = if (state.health.lastCheckTimestamp > 0L) {
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(state.health.lastCheckTimestamp))
    } else {
        "—"
    }

    SectionCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f),
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (state.isWatcherRunning) colors.okSoft else colors.cardSubtle),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.BatterySaver,
                        contentDescription = null,
                        tint = if (state.isWatcherRunning) colors.ok else colors.textMuted,
                        modifier = Modifier.size(21.dp),
                    )
                }
                Column {
                    Text(
                        text = "Chạy ngầm tiết kiệm pin",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary,
                    )
                    Text(
                        text = "${watchdogProfile.label} · Kiểm tra gần nhất: $lastCheckText",
                        style = MaterialTheme.typography.bodyMedium,
                        fontSize = 12.sp,
                        color = colors.textSecondary,
                    )
                }
            }

            Switch(
                checked = state.isWatcherEnabled,
                onCheckedChange = onToggleWatcher,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = colors.ok,
                ),
            )
        }

        Spacer(Modifier.height(10.dp))
        Text(
            text = "Kiến trúc sự kiện (không vòng lặp đánh thức CPU mỗi 30 giây). Tự sửa MILLET ngay khi PowerKeeper can thiệp và nối lại mạng sau khi đổi Wi-Fi / 4G.",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.textSecondary,
        )

        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilledTonalButton(
                onClick = onEnableImmunity,
                enabled = !busy && !state.isFixing,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = if (state.isSelfImmune) colors.okSoft else colors.primarySoft,
                    contentColor = if (state.isSelfImmune) colors.ok else colors.primary,
                ),
            ) {
                if (busy) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                    Icon(
                        imageVector = if (state.isSelfImmune) Icons.Rounded.CheckCircle else Icons.Rounded.Security,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (state.isSelfImmune) "Chế độ Ngân hàng: Bật" else "Cấp quyền chạy ngầm ẩn",
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            OutlinedButton(
                onClick = onOpenSettings,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, colors.border),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Icon(Icons.Rounded.Tune, null, modifier = Modifier.size(16.dp), tint = colors.textPrimary)
                Spacer(Modifier.width(4.dp))
                Text("Tùy chỉnh", fontSize = 12.5.sp, color = colors.textPrimary)
            }
        }
    }
}

@Composable
private fun SleepTimerHomeCard(
    timerState: SleepTimerState,
    onOpenPopup: () -> Unit,
    onAddQuickTile: () -> Unit,
    onAddFiveMinutes: () -> Unit,
    onCancelTimer: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
) {
    val colors = LocalAppColors.current
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var canOverlay by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                canOverlay = Settings.canDrawOverlays(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    var nowMs by remember(timerState.endTimeMillis) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(timerState.isActive, timerState.endTimeMillis) {
        while (timerState.isActive) {
            nowMs = System.currentTimeMillis()
            if (nowMs >= timerState.endTimeMillis) break
            delay(1000L)
        }
    }

    SectionCard(
        borderColor = if (timerState.isActive) colors.primary.copy(alpha = 0.55f) else colors.border,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f),
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.primarySoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Bedtime,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(21.dp),
                    )
                }
                Column {
                    Text(
                        text = "Hẹn giờ ngủ & Dynamic Island",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary,
                    )
                    Text(
                        text = if (timerState.isActive) {
                            if (timerState.volumeKeySkipEnabled) {
                                "Đang khóa vào ${timerState.targetLabel} · Giữ Vol+/− chuyển bài"
                            } else {
                                "Đang khóa vào ${timerState.targetLabel}"
                            }
                        } else {
                            "Nút Toggle nhanh · Tự tắt Spotify / YouTube"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        fontSize = 12.sp,
                        color = colors.textSecondary,
                    )
                }
            }
            StatusPill(
                text = if (timerState.isActive) {
                    SleepTimerManager.formatCountdown(timerState.remainingMillis(nowMs))
                } else {
                    "Sẵn sàng"
                },
                tint = if (timerState.isActive) colors.primary else colors.textSecondary,
                background = if (timerState.isActive) colors.primarySoft else colors.cardSubtle,
            )
        }

        Spacer(Modifier.height(10.dp))

        if (timerState.isActive) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.cardSubtle)
                    .clickable { onOpenPopup() }
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                AppIconImage(packageName = timerState.targetPackage, drawable = null, size = 34.dp)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = timerState.targetLabel,
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(4.dp))
                    LinearProgressIndicator(
                        progress = { timerState.progress(nowMs) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(CircleShape),
                        color = colors.primary,
                        trackColor = colors.border,
                        strokeCap = StrokeCap.Round,
                    )
                }
                Text(
                    text = SleepTimerManager.formatCountdown(timerState.remainingMillis(nowMs)),
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    color = colors.primary,
                    style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                )
            }

            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onAddFiveMinutes,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.primary),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                ) {
                    Icon(Icons.Rounded.Add, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("+5 phút", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
                FilledTonalButton(
                    onClick = onOpenPopup,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = colors.primarySoft,
                        contentColor = colors.primary,
                    ),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                ) {
                    Text("Điều khiển", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                }
                FilledTonalButton(
                    onClick = onCancelTimer,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = colors.dangerSoft,
                        contentColor = colors.danger,
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Text("Hủy", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                }
            }
        } else {
            Text(
                text = "Kéo Thanh điều khiển để hẹn tắt ứng dụng đang nghe nhạc (10p, 30p, 1h, 2h hoặc tùy chọn phút). Mặc định hỗ trợ giữ phím Tăng/Giảm âm lượng để Next/Lùi bài mà không đổi âm lượng.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textSecondary,
            )

            if (!canOverlay) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.warnSoft)
                        .clickable { onOpenOverlaySettings() }
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Bật quyền hiển thị trên app khác để dùng Dynamic Island",
                        fontSize = 11.5.sp,
                        color = colors.warn,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "Bật ngay",
                        fontSize = 11.5.sp,
                        color = colors.warn,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(
                    onClick = onOpenPopup,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = colors.primarySoft,
                        contentColor = colors.primary,
                    ),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                ) {
                    Icon(Icons.Rounded.Timer, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Mở hẹn giờ", fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp)
                }
                OutlinedButton(
                    onClick = onAddQuickTile,
                    modifier = Modifier.weight(1.15f),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, colors.border),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                ) {
                    Icon(Icons.Rounded.AddToQueue, null, modifier = Modifier.size(16.dp), tint = colors.textPrimary)
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = "Thêm nút Toggle",
                        fontSize = 12.5.sp,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun PresetQuickTile(
    preset: AppPreset,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAppColors.current
    val (icon, tint, soft) = when (preset.id) {
        "messaging" -> Triple(Icons.Rounded.ChatBubble, colors.info, colors.infoSoft)
        "push_core" -> Triple(Icons.Rounded.CloudSync, colors.primary, colors.primarySoft)
        "banking_vn" -> Triple(Icons.Rounded.AccountBalance, colors.ok, colors.okSoft)
        else -> Triple(Icons.Rounded.Public, colors.warn, colors.warnSoft)
    }

    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        color = colors.card,
        border = BorderStroke(1.dp, colors.border),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(soft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = preset.label,
                style = MaterialTheme.typography.titleMedium,
                fontSize = 14.sp,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = preset.subtitle,
                style = MaterialTheme.typography.bodyMedium,
                fontSize = 11.5.sp,
                color = colors.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun Color.withAlpha(a: Float): Color = copy(alpha = a)
