package com.nhandev.notificationfix.ui

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.nhandev.notificationfix.NotificationFixApp
import com.nhandev.notificationfix.domain.DetectedForegroundApp
import com.nhandev.notificationfix.domain.OemSettingsNavigator
import com.nhandev.notificationfix.domain.SleepTimerManager
import com.nhandev.notificationfix.domain.SleepTimerState
import com.nhandev.notificationfix.domain.model.AppInfo
import com.nhandev.notificationfix.ui.components.AppIconImage
import com.nhandev.notificationfix.ui.components.StatusPill
import com.nhandev.notificationfix.ui.theme.LocalAppColors
import com.nhandev.notificationfix.ui.theme.NotificationFixTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Translucent popup floating directly over Spotify, TikTok, or any running app
 * when triggered from the Quick Settings Tile, Dynamic Island, or Home Screen.
 *
 * Strictly enforces target-app locking:
 * - While a timer is running for Spotify, opening this popup from TikTok ONLY displays
 *   Spotify's countdown with +5m / +10m / Cancel / Stop Now — never switching to TikTok.
 * - When idle, automatically locks onto the detected foreground/playing app (or lets user pick).
 */
class SleepTimerPopupActivity : ComponentActivity() {

    companion object {
        const val EXTRA_FROM_TILE = "extra_from_tile"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        renderContent()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    private fun renderContent() {
        val container = NotificationFixApp.from(this).container
        setContent {
            val themePref by container.prefs.themeFlow.collectAsState()
            val timerState by container.sleepTimerManager.state.collectAsState()

            NotificationFixTheme(themePreference = themePref) {
                SleepTimerPopupSheet(
                    timerState = timerState,
                    sleepTimerManager = container.sleepTimerManager,
                    loadInstalledApps = { container.appScanner.getAllApps(includeHiddenSystem = false) },
                    onDismiss = { finish() },
                )
            }
        }
    }
}

private data class DurationPreset(val label: String, val minutes: Int)

private val SLEEP_PRESETS = listOf(
    DurationPreset("10 phút", 10),
    DurationPreset("30 phút", 30),
    DurationPreset("1 giờ", 60),
    DurationPreset("2 giờ", 120),
)

@Composable
private fun SleepTimerPopupSheet(
    timerState: SleepTimerState,
    sleepTimerManager: SleepTimerManager,
    loadInstalledApps: suspend () -> List<AppInfo>,
    onDismiss: () -> Unit,
) {
    val colors = LocalAppColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current

    var canOverlay by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var hasVolumeKeyPerm by remember { mutableStateOf(sleepTimerManager.hasVolumeKeySkipPermission()) }
    var hasShellPriv by remember { mutableStateOf(sleepTimerManager.hasShellPrivilege()) }
    var isGrantingVolumePerm by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                canOverlay = Settings.canDrawOverlays(context)
                hasVolumeKeyPerm = sleepTimerManager.hasVolumeKeySkipPermission()
                hasShellPriv = sleepTimerManager.hasShellPrivilege()
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    val grantVolumeKeyPermission: () -> Unit = {
        if (hasShellPriv && !isGrantingVolumePerm) {
            isGrantingVolumePerm = true
            scope.launch {
                val granted = withContext(Dispatchers.IO) {
                    sleepTimerManager.grantVolumeKeySkipPermissionNow()
                }
                hasVolumeKeyPerm = granted
                hasShellPriv = sleepTimerManager.hasShellPrivilege()
                isGrantingVolumePerm = false
            }
        } else if (!hasShellPriv) {
            OemSettingsNavigator.openShizukuApp(context)
        }
    }

    // Scrim backdrop — tapping outside closes popup cleanly back to Spotify/TikTok
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            )
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
            .imePadding()
            .padding(horizontal = 14.dp, vertical = 14.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Surface(
            modifier = Modifier
                .widthIn(max = 440.dp)
                .fillMaxWidth()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}, // absorb clicks inside card
                ),
            shape = RoundedCornerShape(26.dp),
            color = colors.card,
            border = BorderStroke(1.dp, colors.border),
            tonalElevation = 6.dp,
            shadowElevation = 18.dp,
        ) {
            if (timerState.isActive) {
                ActiveTimerContent(
                    timerState = timerState,
                    canOverlay = canOverlay,
                    hasVolumeKeyPerm = hasVolumeKeyPerm,
                    hasShellPriv = hasShellPriv,
                    isGrantingVolumePerm = isGrantingVolumePerm,
                    onAddMinutes = { sleepTimerManager.addMinutes(it) },
                    onToggleIsland = { sleepTimerManager.setDynamicIslandEnabled(it) },
                    onToggleVolumeSkip = { sleepTimerManager.setVolumeKeySkipEnabled(it) },
                    onRequestOverlay = { OemSettingsNavigator.openOverlayPermission(context) },
                    onRequestVolumeKeyPerm = grantVolumeKeyPermission,
                    onCancel = {
                        sleepTimerManager.cancelTimer()
                        onDismiss()
                    },
                    onStopNow = {
                        scope.launch(Dispatchers.IO) {
                            sleepTimerManager.expireAndKillTarget(manualNow = true)
                            withContext(Dispatchers.Main) { onDismiss() }
                        }
                    },
                    onDismiss = onDismiss,
                )
            } else {
                SetupTimerContent(
                    timerState = timerState,
                    sleepTimerManager = sleepTimerManager,
                    canOverlay = canOverlay,
                    hasVolumeKeyPerm = hasVolumeKeyPerm,
                    hasShellPriv = hasShellPriv,
                    isGrantingVolumePerm = isGrantingVolumePerm,
                    loadInstalledApps = loadInstalledApps,
                    onToggleIsland = { sleepTimerManager.setDynamicIslandEnabled(it) },
                    onToggleVolumeSkip = { sleepTimerManager.setVolumeKeySkipEnabled(it) },
                    onRequestOverlay = { OemSettingsNavigator.openOverlayPermission(context) },
                    onRequestVolumeKeyPerm = grantVolumeKeyPermission,
                    onStart = { pkg, label, mins ->
                        sleepTimerManager.startTimer(pkg, label, mins)
                        onDismiss()
                    },
                    onDismiss = onDismiss,
                )
            }
        }
    }
}

@Composable
private fun ActiveTimerContent(
    timerState: SleepTimerState,
    canOverlay: Boolean,
    hasVolumeKeyPerm: Boolean,
    hasShellPriv: Boolean,
    isGrantingVolumePerm: Boolean,
    onAddMinutes: (Int) -> Unit,
    onToggleIsland: (Boolean) -> Unit,
    onToggleVolumeSkip: (Boolean) -> Unit,
    onRequestOverlay: () -> Unit,
    onRequestVolumeKeyPerm: () -> Unit,
    onCancel: () -> Unit,
    onStopNow: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalAppColors.current
    var nowMs by remember(timerState.endTimeMillis) { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(timerState.isActive, timerState.endTimeMillis) {
        while (timerState.isActive) {
            nowMs = System.currentTimeMillis()
            if (nowMs >= timerState.endTimeMillis) break
            delay(500L)
        }
    }

    val rem = timerState.remainingMillis(nowMs)
    val progress = timerState.progress(nowMs)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Drag handle
        Box(
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .width(38.dp)
                .height(4.dp)
                .clip(CircleShape)
                .background(colors.border),
        )

        // Header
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
                        .size(38.dp)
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
                        text = "Hẹn giờ ngủ đang chạy",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary,
                    )
                    Text(
                        text = "Đang khóa vào 1 ứng dụng duy nhất",
                        fontSize = 12.sp,
                        color = colors.textSecondary,
                    )
                }
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(colors.cardSubtle),
            ) {
                Icon(Icons.Rounded.Close, "Đóng", tint = colors.textSecondary, modifier = Modifier.size(18.dp))
            }
        }

        // Locked target app badge card
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(colors.cardSubtle)
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AppIconImage(
                packageName = timerState.targetPackage,
                drawable = null,
                size = 42.dp,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = timerState.targetLabel.ifBlank { timerState.targetPackage },
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "Chuyển sang app khác sẽ không ảnh hưởng đếm ngược này",
                    fontSize = 11.5.sp,
                    color = colors.textSecondary,
                    maxLines = 2,
                )
            }
            StatusPill(
                text = "Đã khóa",
                tint = colors.primary,
                background = colors.primarySoft,
                icon = Icons.Rounded.Lock,
            )
        }

        // Live big countdown + progress
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(colors.primarySoft.copy(alpha = if (colors.isDark) 0.55f else 0.7f))
                .padding(horizontal = 16.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = SleepTimerManager.formatCountdown(rem),
                fontSize = 40.sp,
                fontWeight = FontWeight.Bold,
                color = colors.primary,
                style = MaterialTheme.typography.headlineLarge.copy(fontFeatureSettings = "tnum"),
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Tự động dừng nhạc & đóng ${timerState.targetLabel} khi về 00:00",
                fontSize = 12.sp,
                color = colors.textSecondary,
            )
            Spacer(Modifier.height(12.dp))
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(CircleShape),
                color = colors.primary,
                trackColor = colors.card.copy(alpha = 0.7f),
                strokeCap = StrokeCap.Round,
            )
        }

        // Dynamic Island toggle row
        DynamicIslandToggleRow(
            enabled = timerState.dynamicIslandEnabled,
            canOverlay = canOverlay,
            onToggle = onToggleIsland,
            onRequestOverlay = onRequestOverlay,
        )

        // Hardware volume long-press skip track toggle row
        VolumeKeySkipToggleRow(
            enabled = timerState.volumeKeySkipEnabled,
            hasPermission = hasVolumeKeyPerm,
            hasShellPrivilege = hasShellPriv,
            isGranting = isGrantingVolumePerm,
            onToggle = onToggleVolumeSkip,
            onRequestPermission = onRequestVolumeKeyPerm,
        )

        // Extend time actions (+5m / +10m)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(
                onClick = { onAddMinutes(5) },
                modifier = Modifier
                    .weight(1f)
                    .height(46.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = colors.primary),
            ) {
                Icon(Icons.Rounded.Add, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("+5 phút", fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
            FilledTonalButton(
                onClick = { onAddMinutes(10) },
                modifier = Modifier
                    .weight(1f)
                    .height(46.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = colors.primarySoft,
                    contentColor = colors.primary,
                ),
            ) {
                Icon(Icons.Rounded.MoreTime, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("+10 phút", fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
        }

        // Cancel / Stop Now actions
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            FilledTonalButton(
                onClick = onCancel,
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = colors.dangerSoft,
                    contentColor = colors.danger,
                ),
            ) {
                Icon(Icons.Rounded.Cancel, null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(5.dp))
                Text("Hủy hẹn giờ", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            }
            OutlinedButton(
                onClick = onStopNow,
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, colors.border),
            ) {
                Icon(Icons.Rounded.PowerSettingsNew, null, tint = colors.textPrimary, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(5.dp))
                Text("Tắt app ngay", fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = colors.textPrimary)
            }
        }
    }
}

@Composable
private fun SetupTimerContent(
    timerState: SleepTimerState,
    sleepTimerManager: SleepTimerManager,
    canOverlay: Boolean,
    hasVolumeKeyPerm: Boolean,
    hasShellPriv: Boolean,
    isGrantingVolumePerm: Boolean,
    loadInstalledApps: suspend () -> List<AppInfo>,
    onToggleIsland: (Boolean) -> Unit,
    onToggleVolumeSkip: (Boolean) -> Unit,
    onRequestOverlay: () -> Unit,
    onRequestVolumeKeyPerm: () -> Unit,
    onStart: (pkg: String, label: String, minutes: Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalAppColors.current

    var detectedApp by remember { mutableStateOf(sleepTimerManager.getRecentPrefetchedApp()) }
    var isDetecting by remember { mutableStateOf(detectedApp == null) }
    var showAppPicker by remember { mutableStateOf(false) }
    var allApps by remember { mutableStateOf<List<AppInfo>>(emptyList()) }
    var appSearch by remember { mutableStateOf("") }

    var selectedPresetMins by remember { mutableIntStateOf(30) }
    var customMinutesText by remember { mutableStateOf("") }

    val customParsed = customMinutesText.trim().toIntOrNull()?.takeIf { it in 1..720 }
    val effectiveMinutes = customParsed ?: selectedPresetMins

    LaunchedEffect(Unit) {
        if (detectedApp == null) {
            isDetecting = true
            val found = withContext(Dispatchers.IO) { sleepTimerManager.detectForegroundApp() }
            detectedApp = found
            isDetecting = false
            if (found == null) {
                showAppPicker = true
            }
        }
    }

    LaunchedEffect(showAppPicker) {
        if (showAppPicker && allApps.isEmpty()) {
            allApps = withContext(Dispatchers.IO) { loadInstalledApps() }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Drag handle
        Box(
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .width(38.dp)
                .height(4.dp)
                .clip(CircleShape)
                .background(colors.border),
        )

        // Header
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
                        .size(38.dp)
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
                        text = "Hẹn giờ ngủ",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary,
                    )
                    Text(
                        text = "Tự dừng phát & đóng ứng dụng khi hết giờ",
                        fontSize = 12.sp,
                        color = colors.textSecondary,
                    )
                }
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(colors.cardSubtle),
            ) {
                Icon(Icons.Rounded.Close, "Đóng", tint = colors.textSecondary, modifier = Modifier.size(18.dp))
            }
        }

        // Target app card
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(colors.cardSubtle)
                .clickable { showAppPicker = !showAppPicker }
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val target = detectedApp
            if (isDetecting) {
                CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.4.dp, color = colors.primary)
                Column(modifier = Modifier.weight(1f)) {
                    Text("Đang nhận diện ứng dụng đang mở...", style = MaterialTheme.typography.titleSmall, color = colors.textPrimary)
                    Text("Kiểm tra cửa sổ hiện tại & nhạc đang phát", fontSize = 11.5.sp, color = colors.textSecondary)
                }
            } else if (target != null) {
                AppIconImage(packageName = target.packageName, drawable = null, size = 40.dp)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = target.label,
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = target.source,
                        fontSize = 11.5.sp,
                        color = colors.ok,
                        fontWeight = FontWeight.Medium,
                    )
                }
                Text(
                    text = if (showAppPicker) "Ẩn" else "Đổi app",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.primarySoft)
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.warnSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Apps, null, tint = colors.warn, modifier = Modifier.size(22.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text("Chọn ứng dụng cần hẹn tắt", style = MaterialTheme.typography.titleSmall, color = colors.textPrimary)
                    Text("VD: Spotify, TikTok, YouTube...", fontSize = 11.5.sp, color = colors.textSecondary)
                }
            }
        }

        // Inline searchable app picker
        AnimatedVisibility(visible = showAppPicker) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.cardSubtle)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = appSearch,
                    onValueChange = { appSearch = it },
                    placeholder = { Text("Tìm Spotify, TikTok, YouTube...", fontSize = 13.sp) },
                    leadingIcon = { Icon(Icons.Rounded.Search, null, modifier = Modifier.size(18.dp)) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.primary,
                        unfocusedBorderColor = colors.border,
                        focusedContainerColor = colors.card,
                        unfocusedContainerColor = colors.card,
                    ),
                )

                val filtered = remember(allApps, appSearch) {
                    if (appSearch.isBlank()) allApps.take(30)
                    else allApps.filter {
                        it.label.contains(appSearch, ignoreCase = true) ||
                            it.packageName.contains(appSearch, ignoreCase = true)
                    }.take(30)
                }

                if (allApps.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(80.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.2.dp)
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 180.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        items(filtered, key = { it.packageName }) { app ->
                            val isChosen = detectedApp?.packageName == app.packageName
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (isChosen) colors.primarySoft else Color.Transparent)
                                    .clickable {
                                        detectedApp = DetectedForegroundApp(
                                            packageName = app.packageName,
                                            label = app.label,
                                            source = "Đã chọn thủ công",
                                        )
                                        showAppPicker = false
                                    }
                                    .padding(horizontal = 8.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                AppIconImage(packageName = app.packageName, drawable = app.icon, size = 30.dp)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = app.label,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = app.packageName,
                                        fontSize = 11.sp,
                                        color = colors.textMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Preset time chips (10p, 30p, 1h, 2h)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Chọn thời gian đếm ngược",
                style = MaterialTheme.typography.labelLarge,
                color = colors.textSecondary,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SLEEP_PRESETS.forEach { preset ->
                    val selected = customParsed == null && selectedPresetMins == preset.minutes
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                selectedPresetMins = preset.minutes
                                customMinutesText = ""
                            },
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) colors.primary else colors.cardSubtle,
                        border = BorderStroke(1.dp, if (selected) colors.primary else colors.border),
                    ) {
                        Box(
                            modifier = Modifier.padding(vertical = 11.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = preset.label,
                                fontSize = 12.5.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) Color.White else colors.textPrimary,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            // Custom minutes input
            OutlinedTextField(
                value = customMinutesText,
                onValueChange = { raw ->
                    val digits = raw.filter { it.isDigit() }.take(3)
                    customMinutesText = digits
                },
                label = { Text("Tùy chọn thời gian (tính bằng phút)", fontSize = 12.5.sp) },
                placeholder = { Text("VD: 15, 45, 90...", fontSize = 13.sp) },
                suffix = { Text("phút", fontSize = 12.5.sp, color = colors.textSecondary) },
                leadingIcon = { Icon(Icons.Rounded.Timer, null, modifier = Modifier.size(18.dp), tint = colors.primary) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = colors.primary,
                    unfocusedBorderColor = colors.border,
                    focusedContainerColor = colors.cardSubtle.copy(alpha = 0.5f),
                    unfocusedContainerColor = colors.cardSubtle.copy(alpha = 0.35f),
                ),
            )
        }

        // Dynamic Island toggle
        DynamicIslandToggleRow(
            enabled = timerState.dynamicIslandEnabled,
            canOverlay = canOverlay,
            onToggle = onToggleIsland,
            onRequestOverlay = onRequestOverlay,
        )

        // Hardware volume long-press skip track toggle (ON by default)
        VolumeKeySkipToggleRow(
            enabled = timerState.volumeKeySkipEnabled,
            hasPermission = hasVolumeKeyPerm,
            hasShellPrivilege = hasShellPriv,
            isGranting = isGrantingVolumePerm,
            onToggle = onToggleVolumeSkip,
            onRequestPermission = onRequestVolumeKeyPerm,
        )

        // Start CTA
        val target = detectedApp
        Button(
            onClick = {
                if (target != null) {
                    onStart(target.packageName, target.label, effectiveMinutes)
                }
            },
            enabled = target != null && effectiveMinutes >= 1,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = colors.primary),
        ) {
            Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                text = if (target != null) {
                    "Bắt đầu · ${formatHumanMinutes(effectiveMinutes)}"
                } else {
                    "Chọn ứng dụng để bắt đầu"
                },
                fontWeight = FontWeight.Bold,
                fontSize = 14.5.sp,
            )
        }
    }
}

@Composable
private fun DynamicIslandToggleRow(
    enabled: Boolean,
    canOverlay: Boolean,
    onToggle: (Boolean) -> Unit,
    onRequestOverlay: () -> Unit,
) {
    val colors = LocalAppColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(colors.cardSubtle)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = Icons.Rounded.SmartDisplay,
                    contentDescription = null,
                    tint = colors.primary,
                    modifier = Modifier.size(19.dp),
                )
                Column {
                    Text(
                        text = "Dynamic Island nổi",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.textPrimary,
                    )
                    Text(
                        text = "Tắt tick khi tắt màn hình · Không tốn pin",
                        fontSize = 11.sp,
                        color = colors.textSecondary,
                    )
                }
            }
            Switch(
                checked = enabled,
                onCheckedChange = onToggle,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = colors.primary,
                ),
            )
        }

        if (enabled && !canOverlay) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.warnSoft)
                    .clickable { onRequestOverlay() }
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Cần cấp quyền hiển thị trên app khác",
                    fontSize = 11.5.sp,
                    color = colors.warn,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "Cấp quyền",
                    fontSize = 11.5.sp,
                    color = colors.warn,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
private fun VolumeKeySkipToggleRow(
    enabled: Boolean,
    hasPermission: Boolean,
    hasShellPrivilege: Boolean,
    isGranting: Boolean,
    onToggle: (Boolean) -> Unit,
    onRequestPermission: () -> Unit,
) {
    val colors = LocalAppColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(colors.cardSubtle)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = Icons.Rounded.SkipNext,
                    contentDescription = null,
                    tint = colors.primary,
                    modifier = Modifier.size(19.dp),
                )
                Column {
                    Text(
                        text = "Giữ phím âm lượng để chuyển bài",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.textPrimary,
                    )
                    Text(
                        text = "Giữ Tăng = Next · Giữ Giảm = Lùi · Không tăng âm lượng",
                        fontSize = 11.sp,
                        color = colors.textSecondary,
                    )
                }
            }
            Switch(
                checked = enabled,
                onCheckedChange = onToggle,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = colors.primary,
                ),
            )
        }

        if (enabled && !hasPermission) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.warnSoft)
                    .clickable(enabled = !isGranting) { onRequestPermission() }
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = if (hasShellPrivilege) {
                        "Cần cấp quyền giữ phím âm lượng 1 lần (dùng cả khi tắt màn hình)"
                    } else {
                        "Bật Shizuku 1 lần để cấp quyền giữ phím âm lượng (sau đó tắt vẫn dùng được)"
                    },
                    fontSize = 11.5.sp,
                    color = colors.warn,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                )
                if (isGranting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                        color = colors.warn,
                    )
                } else {
                    Text(
                        text = if (hasShellPrivilege) "Cấp ngay" else "Mở Shizuku",
                        fontSize = 11.5.sp,
                        color = colors.warn,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

private fun formatHumanMinutes(minutes: Int): String {
    val h = minutes / 60
    val m = minutes % 60
    return when {
        h > 0 && m == 0 -> "$h giờ"
        h > 0 -> "${h}g ${m}p"
        else -> "$minutes phút"
    }
}
