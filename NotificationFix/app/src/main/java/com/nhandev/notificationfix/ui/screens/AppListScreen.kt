package com.nhandev.notificationfix.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nhandev.notificationfix.domain.model.ALL_PRESETS
import com.nhandev.notificationfix.ui.components.AppItemCard
import com.nhandev.notificationfix.ui.theme.LocalAppColors
import com.nhandev.notificationfix.viewmodel.AppListViewModel
import com.nhandev.notificationfix.viewmodel.AppStatusFilter

@Composable
fun AppListScreen(
    vm: AppListViewModel,
    isTablet: Boolean,
) {
    val state by vm.uiState.collectAsState()
    val filtered by vm.filteredApps.collectAsState()
    val colors = LocalAppColors.current
    val hPad = if (isTablet) 24.dp else 16.dp

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.canvas),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // ── Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = hPad, end = hPad, top = 12.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = when {
                            state.showingAllInstalled && state.showHiddenSystemPackages -> "Toàn bộ gói hệ thống"
                            state.showingAllInstalled -> "Tất cả ứng dụng"
                            state.activePreset != null -> state.activePreset!!.label
                            else -> "Ứng dụng đề xuất"
                        },
                        style = MaterialTheme.typography.headlineMedium,
                        color = colors.textPrimary,
                    )
                    val fixedCount = filtered.count { state.statusMap[it.packageName]?.isFullyFixed == true }
                    Text(
                        text = "$fixedCount/${filtered.size} ứng dụng đã bảo vệ",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textSecondary,
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (filtered.isNotEmpty()) {
                        val allSelected = filtered.all { state.selectedPkgs.contains(it.packageName) }
                        TextButton(
                            onClick = {
                                if (allSelected) vm.clearSelection() else vm.selectAllFiltered(filtered)
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = if (allSelected) "Bỏ chọn" else "Chọn hết",
                                color = colors.primary,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp,
                            )
                        }
                    }
                    IconButton(
                        onClick = { vm.load() },
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.cardSubtle),
                    ) {
                        Icon(
                            Icons.Rounded.Refresh,
                            contentDescription = "Làm mới",
                            tint = colors.textPrimary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }

            // ── Search bar
            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = { vm.setSearchQuery(it) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = hPad),
                placeholder = {
                    Text("Tìm theo tên hoặc tên gói (vd: zalo, microg)...", fontSize = 13.5.sp, color = colors.textMuted)
                },
                leadingIcon = {
                    Icon(Icons.Rounded.Search, null, tint = colors.textMuted, modifier = Modifier.size(20.dp))
                },
                trailingIcon = {
                    if (state.searchQuery.isNotEmpty()) {
                        IconButton(onClick = { vm.setSearchQuery("") }) {
                            Icon(Icons.Rounded.Close, null, tint = colors.textSecondary, modifier = Modifier.size(18.dp))
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = colors.card,
                    unfocusedContainerColor = colors.card,
                    focusedBorderColor = colors.primary,
                    unfocusedBorderColor = colors.border,
                    focusedTextColor = colors.textPrimary,
                    unfocusedTextColor = colors.textPrimary,
                ),
            )

            Spacer(Modifier.height(10.dp))

            // ── Category Chips ("Tất cả" FIRST lists every app on the phone!)
            LazyRow(
                contentPadding = PaddingValues(horizontal = hPad),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item {
                    CategoryChip(
                        label = "Tất cả",
                        selected = state.showingAllInstalled && !state.showHiddenSystemPackages,
                        onClick = { vm.showAllInstalledApps(includeHiddenSystem = false) },
                    )
                }
                item {
                    CategoryChip(
                        label = "Đề xuất",
                        selected = state.activePreset == null && !state.showingAllInstalled,
                        onClick = { vm.selectPreset(null) },
                    )
                }
                items(ALL_PRESETS) { preset ->
                    CategoryChip(
                        label = preset.label,
                        selected = state.activePreset?.id == preset.id,
                        onClick = { vm.selectPreset(preset) },
                    )
                }
                item {
                    CategoryChip(
                        label = "Gói hệ thống ẩn",
                        selected = state.showingAllInstalled && state.showHiddenSystemPackages,
                        onClick = { vm.toggleHiddenSystemPackages() },
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            // ── Compact Status Segmented Strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = hPad)
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.cardSubtle)
                    .padding(3.dp),
            ) {
                AppStatusFilter.entries.forEach { f ->
                    val selected = state.statusFilter == f
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (selected) colors.card else Color.Transparent)
                            .clickable { vm.setStatusFilter(f) }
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

            // ── Content
            if (state.isLoading) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = colors.primary)
                        Spacer(Modifier.height(12.dp))
                        Text("Đang kiểm tra trạng thái ứng dụng...", color = colors.textSecondary, fontSize = 13.sp)
                    }
                }
            } else if (filtered.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            Icons.Rounded.CheckCircleOutline,
                            contentDescription = null,
                            tint = colors.textMuted,
                            modifier = Modifier.size(48.dp),
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "Không có ứng dụng phù hợp",
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.textSecondary,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Thử đổi bộ lọc hoặc chuyển sang mục Tất cả máy",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textMuted,
                        )
                    }
                }
            } else {
                val bottomSpace = if (state.selectedPkgs.isNotEmpty()) 96.dp else 20.dp
                if (isTablet) {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(2),
                        contentPadding = PaddingValues(start = hPad, end = hPad, bottom = bottomSpace),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(filtered, key = { it.packageName }) { app ->
                            AppItemCard(
                                app = app,
                                status = state.statusMap[app.packageName],
                                isSelected = state.selectedPkgs.contains(app.packageName),
                                isToggling = state.togglingPkgs.contains(app.packageName),
                                onToggleSelect = { vm.toggleSelection(app.packageName) },
                                onToggleFix = { vm.toggleAppFix(app.packageName, app.label) },
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(start = hPad, end = hPad, bottom = bottomSpace),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(filtered, key = { it.packageName }) { app ->
                            AppItemCard(
                                app = app,
                                status = state.statusMap[app.packageName],
                                isSelected = state.selectedPkgs.contains(app.packageName),
                                isToggling = state.togglingPkgs.contains(app.packageName),
                                onToggleSelect = { vm.toggleSelection(app.packageName) },
                                onToggleFix = { vm.toggleAppFix(app.packageName, app.label) },
                            )
                        }
                    }
                }
            }
        }

        // ── Floating Multi-Select Action Bar
        AnimatedVisibility(
            visible = state.selectedPkgs.isNotEmpty(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = hPad, vertical = 14.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = colors.card,
                border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.4f)),
                shadowElevation = 8.dp,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { vm.fixSelected() },
                        enabled = !state.isFixing,
                        modifier = Modifier.weight(1.3f),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = colors.primary),
                    ) {
                        Icon(Icons.Rounded.Bolt, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Tối ưu ${state.selectedPkgs.size} app", fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                    }
                    OutlinedButton(
                        onClick = { vm.restoreSelected() },
                        enabled = !state.isFixing,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, colors.border),
                    ) {
                        Text("Hoàn tác", fontSize = 13.sp, color = colors.textPrimary)
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = LocalAppColors.current
    Surface(
        modifier = Modifier
            .clip(RoundedCornerShape(100.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(100.dp),
        color = if (selected) colors.primary else colors.card,
        border = BorderStroke(1.dp, if (selected) colors.primary else colors.border),
    ) {
        Text(
            text = label,
            color = if (selected) Color.White else colors.textSecondary,
            fontSize = 12.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
        )
    }
}
