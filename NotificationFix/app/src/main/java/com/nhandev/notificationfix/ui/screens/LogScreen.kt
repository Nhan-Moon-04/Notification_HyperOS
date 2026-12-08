package com.nhandev.notificationfix.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nhandev.notificationfix.domain.model.FixLogEntry
import com.nhandev.notificationfix.ui.components.SectionCard
import com.nhandev.notificationfix.ui.theme.LocalAppColors
import com.nhandev.notificationfix.viewmodel.AppListViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class LogFilter(val label: String) {
    ALL("Tất cả"),
    SUCCESS("Thành công"),
    FAILED("Cảnh báo"),
}

@Composable
fun LogScreen(
    vm: AppListViewModel,
    isTablet: Boolean,
) {
    val state by vm.uiState.collectAsState()
    val colors = LocalAppColors.current
    val hPad = if (isTablet) 24.dp else 16.dp

    var filter by remember { mutableStateOf(LogFilter.ALL) }
    val allLogs = state.fixLogs
    val visibleLogs = remember(allLogs, filter) {
        when (filter) {
            LogFilter.ALL -> allLogs
            LogFilter.SUCCESS -> allLogs.filter { it.success }
            LogFilter.FAILED -> allLogs.filter { !it.success }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.canvas),
    ) {
        // ── Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = hPad, end = hPad, top = 12.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column {
                Text(
                    text = "Nhật ký hệ thống",
                    style = MaterialTheme.typography.headlineMedium,
                    color = colors.textPrimary,
                )
                Text(
                    text = "${allLogs.size} sự kiện được lưu cục bộ (không cần mạng)",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary,
                )
            }
            if (allLogs.isNotEmpty()) {
                OutlinedButton(
                    onClick = { vm.clearLogs() },
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, colors.danger.copy(alpha = 0.4f)),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Icon(Icons.Rounded.DeleteOutline, null, tint = colors.danger, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Xóa", color = colors.danger, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        if (allLogs.isNotEmpty()) {
            // ── Metrics strip
            val okCount = allLogs.count { it.success }
            val errCount = allLogs.size - okCount
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = hPad),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                LogMetricChip("Tổng cộng", "${allLogs.size}", colors.primary, colors.primarySoft, Modifier.weight(1f))
                LogMetricChip("Thành công", "$okCount", colors.ok, colors.okSoft, Modifier.weight(1f))
                LogMetricChip("Cảnh báo", "$errCount", colors.warn, colors.warnSoft, Modifier.weight(1f))
            }

            Spacer(Modifier.height(10.dp))

            // ── Segmented filter
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = hPad)
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.cardSubtle)
                    .padding(3.dp),
            ) {
                LogFilter.entries.forEach { f ->
                    val selected = filter == f
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (selected) colors.card else Color.Transparent)
                            .clickable { filter = f }
                            .padding(vertical = 7.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = f.label,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) colors.textPrimary else colors.textSecondary,
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
        }

        if (visibleLogs.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(CircleShape)
                            .background(colors.cardSubtle),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.History, null, tint = colors.textMuted, modifier = Modifier.size(32.dp))
                    }
                    Spacer(Modifier.height(12.dp))
                    Text("Chưa có nhật ký nào", style = MaterialTheme.typography.titleMedium, color = colors.textSecondary)
                    Spacer(Modifier.height(4.dp))
                    Text("Các thao tác tối ưu sẽ được ghi lại tại đây", style = MaterialTheme.typography.bodyMedium, color = colors.textMuted)
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(start = hPad, end = hPad, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(visibleLogs, key = { "${it.id}-${it.timestamp}" }) { entry ->
                    LogEntryCard(entry = entry)
                }
            }
        }
    }
}

@Composable
private fun LogMetricChip(
    label: String,
    value: String,
    tint: Color,
    softBg: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = softBg,
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
            Text(label, fontSize = 11.sp, color = tint)
            Text(
                text = value,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = tint,
                style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
            )
        }
    }
}

@Composable
private fun LogEntryCard(entry: FixLogEntry) {
    val colors = LocalAppColors.current
    val timeStr = remember(entry.timestamp) {
        SimpleDateFormat("HH:mm:ss · dd/MM", Locale.getDefault()).format(Date(entry.timestamp))
    }
    val tint = if (entry.success) colors.ok else colors.warn
    val soft = if (entry.success) colors.okSoft else colors.warnSoft

    SectionCard(contentPadding = PaddingValues(13.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(soft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (entry.success) Icons.Rounded.Check else Icons.Rounded.PriorityHigh,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(18.dp),
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = entry.appLabel.ifBlank { entry.packageName },
                        style = MaterialTheme.typography.titleMedium,
                        fontSize = 13.5.sp,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = timeStr,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textMuted,
                    )
                }
                if (entry.message.isNotBlank()) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = entry.message,
                        style = MaterialTheme.typography.bodyMedium,
                        fontSize = 12.5.sp,
                        color = colors.textSecondary,
                    )
                }
            }
        }
    }
}
