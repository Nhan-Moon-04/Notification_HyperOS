package com.nhandev.notificationfix.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nhandev.notificationfix.domain.OemSettingsNavigator
import com.nhandev.notificationfix.domain.model.ThemePreference
import com.nhandev.notificationfix.domain.model.WatchdogProfile
import com.nhandev.notificationfix.ui.components.SectionCard
import com.nhandev.notificationfix.ui.components.StatusPill
import com.nhandev.notificationfix.ui.theme.LocalAppColors
import com.nhandev.notificationfix.viewmodel.AppListViewModel

@Composable
fun SettingsScreen(
    vm: AppListViewModel,
    isTablet: Boolean,
) {
    val state by vm.uiState.collectAsState()
    val themePref by vm.themePreference.collectAsState()
    val watchdogProfile by vm.watchdogProfile.collectAsState()
    val colors = LocalAppColors.current
    val context = LocalContext.current
    val profile = state.deviceProfile
    val hPad = if (isTablet) 24.dp else 16.dp

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.canvas),
        contentPadding = PaddingValues(start = hPad, end = hPad, top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Column {
                Text(
                    text = "Cài đặt & Công cụ",
                    style = MaterialTheme.typography.headlineMedium,
                    color = colors.textPrimary,
                )
                Text(
                    text = "Giao diện sáng tối, mức tiết kiệm pin và lối tắt hệ thống",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary,
                )
            }
        }

        // ── 1. Theme Switcher (Light / Dark / System)
        item {
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Rounded.Palette, null, tint = colors.primary, modifier = Modifier.size(20.dp))
                    Text("Giao diện hiển thị", style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
                }
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.cardSubtle)
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    ThemePreference.entries.forEach { pref ->
                        val selected = themePref == pref
                        val icon = when (pref) {
                            ThemePreference.SYSTEM -> Icons.Rounded.BrightnessAuto
                            ThemePreference.LIGHT -> Icons.Rounded.LightMode
                            ThemePreference.DARK -> Icons.Rounded.DarkMode
                        }
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (selected) colors.card else Color.Transparent)
                                .clickable { vm.setThemePreference(pref) }
                                .padding(vertical = 9.dp, horizontal = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = if (selected) colors.primary else colors.textSecondary,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = pref.label,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) colors.textPrimary else colors.textSecondary,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }

        // ── 2. Battery & Watchdog Profile
        item {
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Rounded.BatteryChargingFull, null, tint = colors.ok, modifier = Modifier.size(20.dp))
                    Text("Chế độ chạy ngầm & Pin", style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Cả 3 chế độ đều chạy theo sự kiện hệ thống (ContentObserver + NetworkCallback) để không hao pin nền.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary,
                )
                Spacer(Modifier.height(12.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    WatchdogProfile.entries.forEach { option ->
                        val selected = watchdogProfile == option
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { vm.setWatchdogProfile(option) },
                            shape = RoundedCornerShape(14.dp),
                            color = if (selected) colors.primarySoft else colors.cardSubtle,
                            border = BorderStroke(1.dp, if (selected) colors.primary else colors.border),
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(
                                    selected = selected,
                                    onClick = { vm.setWatchdogProfile(option) },
                                    colors = RadioButtonDefaults.colors(selectedColor = colors.primary),
                                )
                                Spacer(Modifier.width(4.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = option.label,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontSize = 14.sp,
                                        color = colors.textPrimary,
                                    )
                                    Text(
                                        text = option.description,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontSize = 12.sp,
                                        color = colors.textSecondary,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // ── 3. Bank Mode & System Shortcuts
        item {
            SectionCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Rounded.AccountBalance, null, tint = colors.ok, modifier = Modifier.size(20.dp))
                        Text("Chế độ App Ngân hàng", style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
                    }
                    StatusPill(
                        text = if (state.hasWriteSettingsPermission) "Sẵn sàng" else "Chưa cấp quyền",
                        tint = if (state.hasWriteSettingsPermission) colors.ok else colors.warn,
                        background = if (state.hasWriteSettingsPermission) colors.okSoft else colors.warnSoft,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Sau khi tối ưu xong bằng Shizuku, các quyền AppOps, Doze và WRITE_SETTINGS được lưu vĩnh viễn. Bạn có thể tắt Tùy chọn nhà phát triển để mở VCB, MB, Techcombank bình thường.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary,
                )
                Spacer(Modifier.height(12.dp))

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ShortcutActionRow(
                        icon = Icons.Rounded.DeveloperMode,
                        title = "Mở Tùy chọn nhà phát triển",
                        subtitle = "Gạt TẮT để dùng các ứng dụng Ngân hàng VN",
                        onClick = { OemSettingsNavigator.openDeveloperOptions(context) },
                    )
                    ShortcutActionRow(
                        icon = Icons.Rounded.AdminPanelSettings,
                        title = if (profile?.isLenovoZui == true)
                            "Mở Lenovo ZUI SafeCenter"
                        else
                            "Mở Tự khởi chạy (Autostart)",
                        subtitle = if (profile?.isLenovoZui == true)
                            "Kiểm tra danh sách chạy ngầm trên máy tính bảng Lenovo"
                        else
                            "Kiểm tra quyền Tự khởi chạy của HyperOS",
                        onClick = { OemSettingsNavigator.openOemAutostart(context, profile?.isLenovoZui == true) },
                    )
                    ShortcutActionRow(
                        icon = Icons.Rounded.EditAttributes,
                        title = "Quyền Sửa cài đặt hệ thống (WRITE_SETTINGS)",
                        subtitle = if (state.hasWriteSettingsPermission) "Đã cấp — tự sửa MILLET không cần Shizuku"
                        else "Bấm để cấp quyền cho NotificationFix",
                        onClick = { OemSettingsNavigator.openWriteSettings(context) },
                    )
                    ShortcutActionRow(
                        icon = Icons.Rounded.BatteryStd,
                        title = "Bỏ qua tối ưu hóa pin (Doze)",
                        subtitle = "Đảm bảo NotificationFix không bị hệ thống tắt",
                        onClick = { OemSettingsNavigator.openBatterySettings(context) },
                    )
                }
            }
        }

        // ── 4. Device & Connection Diagnostics
        item {
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Rounded.PermDeviceInformation, null, tint = colors.info, modifier = Modifier.size(20.dp))
                    Text("Chẩn đoán thiết bị", style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
                }
                Spacer(Modifier.height(12.dp))
                DiagnosticRow("Thiết bị", profile?.displayName ?: "—")
                DiagnosticRow("Phiên bản ROM", profile?.osVersionLabel ?: "—")
                DiagnosticRow("Android", "Android ${profile?.androidRelease ?: "—"} (API ${profile?.sdkVersion ?: "—"})")
                DiagnosticRow("Loại màn hình", if (profile?.isTablet == true) "Máy tính bảng (Tablet)" else "Điện thoại")
                profile?.socModel?.takeIf { it.isNotBlank() }?.let { soc ->
                    DiagnosticRow("Vi xử lý", soc)
                }
                DiagnosticRow("Số dịch vụ Google / microG", "${state.health.installedMicroGPackages.size} gói")
                DiagnosticRow("Số lần tự phục hồi MILLET", "${state.health.repairCount} lần")
            }
        }
    }
}

@Composable
private fun ShortcutActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    val colors = LocalAppColors.current
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = colors.cardSubtle,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, tint = colors.primary, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontSize = 13.5.sp, color = colors.textPrimary)
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, fontSize = 11.5.sp, color = colors.textSecondary)
            }
            Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = colors.textMuted, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun DiagnosticRow(label: String, value: String) {
    val colors = LocalAppColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, fontSize = 13.sp, color = colors.textSecondary)
        Text(
            text = value,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = colors.textPrimary,
            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
        )
    }
}
