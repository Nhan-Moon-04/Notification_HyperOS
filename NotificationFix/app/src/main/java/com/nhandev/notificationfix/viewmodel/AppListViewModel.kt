package com.nhandev.notificationfix.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.nhandev.notificationfix.AppContainer
import com.nhandev.notificationfix.domain.DeviceProfile
import com.nhandev.notificationfix.domain.FixEngine
import com.nhandev.notificationfix.domain.MilletWatcherService
import com.nhandev.notificationfix.domain.SleepTimerState
import com.nhandev.notificationfix.domain.WatchdogAlarmReceiver
import com.nhandev.notificationfix.domain.model.AppInfo
import com.nhandev.notificationfix.domain.model.AppPreset
import com.nhandev.notificationfix.domain.model.AppStatus
import com.nhandev.notificationfix.domain.model.ConnectionHealth
import com.nhandev.notificationfix.domain.model.FixLogEntry
import com.nhandev.notificationfix.domain.model.PrivilegeMode
import com.nhandev.notificationfix.domain.model.ThemePreference
import com.nhandev.notificationfix.domain.model.WatchdogProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class AppStatusFilter(val label: String) {
    ALL("Mọi trạng thái"),
    UNFIXED("Cần tối ưu"),
    FIXED("Đã bảo vệ"),
}

data class AppListUiState(
    val allApps: List<AppInfo> = emptyList(),
    val statusMap: Map<String, AppStatus> = emptyMap(),
    val selectedPkgs: Set<String> = emptySet(),
    val searchQuery: String = "",
    val activePreset: AppPreset? = null,
    val showingAllInstalled: Boolean = true,
    val showHiddenSystemPackages: Boolean = false,
    val statusFilter: AppStatusFilter = AppStatusFilter.ALL,
    val isLoading: Boolean = true,
    val isFixing: Boolean = false,
    val fixProgress: Float = 0f,
    val fixCurrentApp: String = "",
    val bannerMessage: String? = null,
    val bannerIsError: Boolean = false,
    val privilegeMode: PrivilegeMode = PrivilegeMode.NONE,
    val fixLogs: List<FixLogEntry> = emptyList(),
    val togglingPkgs: Set<String> = emptySet(),
    val deviceProfile: DeviceProfile? = null,
    val health: ConnectionHealth = ConnectionHealth(),
    val isWatcherRunning: Boolean = false,
    val isWatcherEnabled: Boolean = true,
    val hasWriteSettingsPermission: Boolean = false,
    val isSelfImmune: Boolean = false,
    val isBusyCard: String? = null, // "optimize" | "zalo" | "microg" | "ping" | "immunity"
)

class AppListViewModel(
    private val container: AppContainer,
) : ViewModel() {

    private val context get() = container.appContext
    private val scanner get() = container.appScanner
    private val checker get() = container.statusChecker
    private val fixEngine get() = container.fixEngine
    private val shell get() = container.shell
    private val prefs get() = container.prefs

    private val _uiState = MutableStateFlow(
        AppListUiState(
            fixLogs = prefs.loadLogs(),
            isWatcherRunning = MilletWatcherService.isRunningFlow.value,
            isWatcherEnabled = prefs.isWatcherEnabled,
            hasWriteSettingsPermission = MilletWatcherService.canWriteSettings(context),
        )
    )
    val uiState: StateFlow<AppListUiState> = _uiState.asStateFlow()

    val themePreference: StateFlow<ThemePreference> = prefs.themeFlow
    val watchdogProfile: StateFlow<WatchdogProfile> = prefs.watchdogProfileFlow
    val sleepTimerState: StateFlow<SleepTimerState> = container.sleepTimerManager.state

    val filteredApps: StateFlow<List<AppInfo>> = combine(_uiState) { states ->
        val s = states[0]
        s.allApps.filter { app ->
            val matchesSearch = s.searchQuery.isBlank() ||
                app.label.contains(s.searchQuery, ignoreCase = true) ||
                app.packageName.contains(s.searchQuery, ignoreCase = true)
            val isFixed = s.statusMap[app.packageName]?.isFullyFixed == true
            val matchesStatus = when (s.statusFilter) {
                AppStatusFilter.ALL -> true
                AppStatusFilter.UNFIXED -> !isFixed
                AppStatusFilter.FIXED -> isFixed
            }
            matchesSearch && matchesStatus
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        viewModelScope.launch {
            MilletWatcherService.isRunningFlow.collect { running ->
                _uiState.value = _uiState.value.copy(isWatcherRunning = running)
            }
        }
        load()
    }

    fun load() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true)
            withContext(Dispatchers.IO) {
                val privilege = shell.detectMode()
                val profile = fixEngine.getDeviceProfile(forceRefresh = true)
                val apps = when {
                    _uiState.value.showingAllInstalled -> scanner.getAllApps(_uiState.value.showHiddenSystemPackages)
                    _uiState.value.activePreset != null -> scanner.getPresetApps(_uiState.value.activePreset!!)
                    else -> scanner.getRecommendedApps()
                }
                val statuses = checker.checkApps(apps.map { it.packageName })
                val health = checker.checkConnectionHealth()
                val hasWrite = MilletWatcherService.canWriteSettings(context)
                val selfImmune = fixEngine.isSelfImmune()

                _uiState.value = _uiState.value.copy(
                    allApps = apps,
                    statusMap = statuses,
                    privilegeMode = privilege,
                    deviceProfile = profile,
                    health = health,
                    hasWriteSettingsPermission = hasWrite,
                    isSelfImmune = selfImmune,
                    isLoading = false,
                )
            }
        }
    }

    fun refreshQuickState() {
        viewModelScope.launch(Dispatchers.IO) {
            val privilege = shell.detectMode()
            val profile = fixEngine.getDeviceProfile()
            val health = checker.checkConnectionHealth()
            val hasWrite = MilletWatcherService.canWriteSettings(context)
            val selfImmune = fixEngine.isSelfImmune()
            _uiState.value = _uiState.value.copy(
                privilegeMode = privilege,
                deviceProfile = profile,
                health = health,
                hasWriteSettingsPermission = hasWrite,
                isSelfImmune = selfImmune,
                isWatcherEnabled = prefs.isWatcherEnabled,
            )
        }
    }

    // ── Theme & Watchdog Profile ─────────────────────────────────────────────

    fun setThemePreference(pref: ThemePreference) {
        prefs.setTheme(pref)
    }

    fun setWatchdogProfile(profile: WatchdogProfile) {
        prefs.setWatchdogProfile(profile)
        viewModelScope.launch(Dispatchers.IO) {
            if (prefs.isWatcherEnabled) {
                WatchdogAlarmReceiver.schedulePeriodicCheck(context)
                if (shell.hasPrivilege) {
                    if (profile.enableShellDaemon) {
                        val log = fixEngine.deployAndStartShellDaemon()
                        appendLogs(listOf(log))
                    } else {
                        fixEngine.stopShellDaemon()
                    }
                }
            }
        }
    }

    fun toggleWatcherService(enabled: Boolean) {
        prefs.isWatcherEnabled = enabled
        _uiState.value = _uiState.value.copy(isWatcherEnabled = enabled)
        if (enabled) {
            MilletWatcherService.start(context, maintenancePing = true)
            WatchdogAlarmReceiver.schedulePeriodicCheck(context)
        } else {
            MilletWatcherService.stop(context)
            viewModelScope.launch(Dispatchers.IO) {
                fixEngine.stopShellDaemon()
            }
        }
    }

    fun requestShizukuPermission() {
        if (shell.shizuku.isAvailable) {
            shell.shizuku.requestPermission()
        } else {
            showBanner("Shizuku chưa chạy. Vui lòng mở app Shizuku và khởi động trước.", isError = true)
        }
    }

    fun dismissBanner() {
        _uiState.value = _uiState.value.copy(bannerMessage = null)
    }

    fun showInfoBanner(message: String, isError: Boolean = false) {
        showBanner(message, isError)
    }

    // ── Sleep Timer Quick Controls ───────────────────────────────────────────

    fun addSleepMinutes(extraMinutes: Int = 5) {
        val updated = container.sleepTimerManager.addMinutes(extraMinutes)
        if (updated != null) {
            showBanner("Đã cộng thêm +$extraMinutes phút cho ${updated.targetLabel}")
        }
    }

    fun cancelSleepTimer() {
        container.sleepTimerManager.cancelTimer()
        _uiState.value = _uiState.value.copy(fixLogs = prefs.loadLogs())
        showBanner("Đã hủy hẹn giờ ngủ")
    }

    fun stopSleepTargetNow() {
        viewModelScope.launch(Dispatchers.IO) {
            container.sleepTimerManager.expireAndKillTarget(manualNow = true)
            _uiState.value = _uiState.value.copy(fixLogs = prefs.loadLogs())
            showBanner("Đã dừng phát và đóng ứng dụng hẹn ngủ")
        }
    }

    fun setDynamicIslandEnabled(enabled: Boolean) {
        container.sleepTimerManager.setDynamicIslandEnabled(enabled)
    }

    fun setVolumeKeySkipEnabled(enabled: Boolean) {
        container.sleepTimerManager.setVolumeKeySkipEnabled(enabled)
    }

    private fun showBanner(message: String, isError: Boolean = false) {
        _uiState.value = _uiState.value.copy(bannerMessage = message, bannerIsError = isError)
    }

    private fun appendLogs(entries: List<FixLogEntry>) {
        if (entries.isEmpty()) return
        val combined = (entries + _uiState.value.fixLogs).sortedByDescending { it.timestamp }.take(150)
        prefs.saveLogs(combined)
        _uiState.value = _uiState.value.copy(fixLogs = combined)
    }

    fun clearLogs() {
        prefs.clearLogs()
        _uiState.value = _uiState.value.copy(fixLogs = emptyList())
    }

    // ── Filters & Selection ──────────────────────────────────────────────────

    fun setSearchQuery(q: String) {
        _uiState.value = _uiState.value.copy(searchQuery = q)
    }

    fun setStatusFilter(filter: AppStatusFilter) {
        _uiState.value = _uiState.value.copy(statusFilter = filter)
    }

    fun selectPreset(preset: AppPreset?) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                activePreset = preset,
                showingAllInstalled = false,
                isLoading = true,
                selectedPkgs = emptySet(),
            )
            withContext(Dispatchers.IO) {
                val apps = if (preset == null) scanner.getRecommendedApps() else scanner.getPresetApps(preset)
                val statuses = checker.checkApps(apps.map { it.packageName })
                _uiState.value = _uiState.value.copy(
                    allApps = apps,
                    statusMap = statuses,
                    isLoading = false,
                )
            }
        }
    }

    fun showAllInstalledApps(includeHiddenSystem: Boolean = _uiState.value.showHiddenSystemPackages) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                activePreset = null,
                showingAllInstalled = true,
                showHiddenSystemPackages = includeHiddenSystem,
                isLoading = true,
                selectedPkgs = emptySet(),
            )
            withContext(Dispatchers.IO) {
                val apps = scanner.getAllApps(includeHiddenSystem = includeHiddenSystem)
                val statuses = checker.checkApps(apps.map { it.packageName })
                _uiState.value = _uiState.value.copy(
                    allApps = apps,
                    statusMap = statuses,
                    isLoading = false,
                )
            }
        }
    }

    fun toggleHiddenSystemPackages() {
        showAllInstalledApps(includeHiddenSystem = !_uiState.value.showHiddenSystemPackages)
    }

    fun toggleSelection(pkg: String) {
        val cur = _uiState.value.selectedPkgs.toMutableSet()
        if (!cur.add(pkg)) cur.remove(pkg)
        _uiState.value = _uiState.value.copy(selectedPkgs = cur)
    }

    fun selectAllFiltered(apps: List<AppInfo>) {
        _uiState.value = _uiState.value.copy(
            selectedPkgs = _uiState.value.selectedPkgs + apps.map { it.packageName }
        )
    }

    fun clearSelection() {
        _uiState.value = _uiState.value.copy(selectedPkgs = emptySet())
    }

    // ── Core 1-Tap Actions ───────────────────────────────────────────────────

    fun autoOptimizeForDevice() {
        if (!requirePrivilege()) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isBusyCard = "optimize",
                isFixing = true,
                fixProgress = 0.15f,
                fixCurrentApp = "Nhận diện phần cứng & cấu hình tối ưu...",
            )
            withContext(Dispatchers.IO) {
                val recommended = scanner.getRecommendedApps().map { it.packageName }
                val profile = fixEngine.getDeviceProfile(forceRefresh = true)

                _uiState.value = _uiState.value.copy(
                    fixProgress = 0.45f,
                    fixCurrentApp = "Áp dụng 8 lớp bảo vệ cho ${profile.displayName}...",
                )
                val logs = fixEngine.autoOptimizeForDevice(recommended)

                _uiState.value = _uiState.value.copy(
                    fixProgress = 0.85f,
                    fixCurrentApp = "Kiểm tra lại microG, Zalo & trạng thái kết nối...",
                )
                val statuses = checker.checkApps(_uiState.value.allApps.map { it.packageName })
                val health = checker.checkConnectionHealth()
                val hasWrite = MilletWatcherService.canWriteSettings(context)
                val selfImmune = fixEngine.isSelfImmune()

                appendLogs(logs)
                _uiState.value = _uiState.value.copy(
                    isBusyCard = null,
                    isFixing = false,
                    fixProgress = 1f,
                    fixCurrentApp = "",
                    deviceProfile = profile,
                    statusMap = statuses,
                    health = health,
                    hasWriteSettingsPermission = hasWrite,
                    isSelfImmune = selfImmune,
                    bannerMessage = "Đã tối ưu toàn diện cho ${profile.displayName} (${profile.badgeLabel}). microG & Zalo đã được bảo vệ!",
                    bannerIsError = false,
                )
            }
            prefs.isWatcherEnabled = true
            MilletWatcherService.start(context)
            WatchdogAlarmReceiver.schedulePeriodicCheck(context)
        }
    }

    fun protectMicroGAndFcm() {
        if (!requirePrivilege()) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isBusyCard = "microg")
            withContext(Dispatchers.IO) {
                val logs = fixEngine.protectPushCoreAndMicroG()
                val health = checker.checkConnectionHealth()
                val pushPkgs = fixEngine.getInstalledPushCorePackages()
                    .filter { pkg -> _uiState.value.allApps.any { it.packageName == pkg } }
                val updatedMap = _uiState.value.statusMap.toMutableMap()
                if (pushPkgs.isNotEmpty()) {
                    updatedMap.putAll(checker.checkApps(pushPkgs))
                }
                appendLogs(logs)
                _uiState.value = _uiState.value.copy(
                    isBusyCard = null,
                    health = health,
                    statusMap = updatedMap,
                    bannerMessage = "Đã bảo vệ & gửi nhịp tim kết nối cho ${health.installedMicroGPackages.size} dịch vụ Google/microG!",
                    bannerIsError = false,
                )
            }
        }
    }

    fun fixZaloVoIP() {
        if (!requirePrivilege()) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isBusyCard = "zalo")
            withContext(Dispatchers.IO) {
                val logs = fixEngine.fixZaloVoIPProtection()
                val health = checker.checkConnectionHealth()
                val updatedMap = _uiState.value.statusMap.toMutableMap()
                if (fixEngine.isPackageInstalled(FixEngine.ZALO_PACKAGE)) {
                    updatedMap[FixEngine.ZALO_PACKAGE] = checker.checkApp(FixEngine.ZALO_PACKAGE)
                }
                appendLogs(logs)
                val ok = logs.any { it.success }
                _uiState.value = _uiState.value.copy(
                    isBusyCard = null,
                    health = health,
                    statusMap = updatedMap,
                    bannerMessage = if (ok)
                        "Đã mở khóa toàn bộ quyền cuộc gọi & tin nhắn Zalo (Full-Screen Call + 10021 + TCP Netpolicy)!"
                    else
                        logs.firstOrNull()?.message ?: "Không tìm thấy Zalo trên thiết bị",
                    bannerIsError = !ok,
                )
            }
        }
    }

    fun pingConnectionsNow() {
        if (!requirePrivilege()) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isBusyCard = "ping")
            withContext(Dispatchers.IO) {
                val entry = fixEngine.pingPushConnections()
                val health = checker.checkConnectionHealth()
                appendLogs(listOf(entry))
                _uiState.value = _uiState.value.copy(
                    isBusyCard = null,
                    health = health,
                    bannerMessage = entry.message,
                    bannerIsError = !entry.success,
                )
            }
        }
    }

    fun enableSelfImmunityAndBankMode() {
        if (!requirePrivilege()) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isBusyCard = "immunity")
            withContext(Dispatchers.IO) {
                val logs = mutableListOf(fixEngine.grantSelfImmunity())
                if (prefs.getWatchdogProfile().enableShellDaemon) {
                    logs += fixEngine.deployAndStartShellDaemon()
                }
                val hasWrite = MilletWatcherService.canWriteSettings(context)
                val selfImmune = fixEngine.isSelfImmune()
                appendLogs(logs)
                _uiState.value = _uiState.value.copy(
                    isBusyCard = null,
                    hasWriteSettingsPermission = hasWrite,
                    isSelfImmune = selfImmune,
                    isWatcherEnabled = true,
                    bannerMessage = "Đã kích hoạt quyền Bất Tử & Chế độ Ngân hàng. Bạn có thể tắt Developer Options an toàn!",
                    bannerIsError = false,
                )
            }
            prefs.isWatcherEnabled = true
            MilletWatcherService.start(context)
            WatchdogAlarmReceiver.schedulePeriodicCheck(context)
        }
    }

    // ── Single & Batch App Actions ───────────────────────────────────────────

    fun toggleAppFix(packageName: String, label: String) {
        if (!requirePrivilege()) return
        val currentlyFixed = _uiState.value.statusMap[packageName]?.isFullyFixed == true
        _uiState.value = _uiState.value.copy(togglingPkgs = _uiState.value.togglingPkgs + packageName)

        viewModelScope.launch(Dispatchers.IO) {
            val logs = if (currentlyFixed) {
                fixEngine.restoreAll(packageName, label)
            } else {
                fixEngine.fixAll(packageName, label, includeCore = false)
            }
            val newStatus = checker.checkApp(packageName)
            val health = checker.checkConnectionHealth()
            val updatedMap = _uiState.value.statusMap.toMutableMap().apply { put(packageName, newStatus) }
            appendLogs(logs)
            _uiState.value = _uiState.value.copy(
                statusMap = updatedMap,
                health = health,
                togglingPkgs = _uiState.value.togglingPkgs - packageName,
            )
        }
    }

    fun fixSelected() {
        if (!requirePrivilege()) return
        val selected = _uiState.value.selectedPkgs.toList()
        if (selected.isEmpty()) return

        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isFixing = true,
                fixProgress = 0.08f,
                fixCurrentApp = "Bảo vệ lõi Google / microG...",
            )
            withContext(Dispatchers.IO) {
                val logs = mutableListOf<FixLogEntry>()
                logs += fixEngine.protectPushCoreAndMicroG()
                selected.forEachIndexed { idx, pkg ->
                    val label = _uiState.value.allApps.find { it.packageName == pkg }?.label ?: pkg
                    _uiState.value = _uiState.value.copy(
                        fixProgress = ((idx + 1).toFloat() / (selected.size + 1)).coerceIn(0.1f, 0.9f),
                        fixCurrentApp = "Đang tối ưu $label (${idx + 1}/${selected.size})",
                    )
                    logs += fixEngine.fixAll(pkg, label, includeCore = false)
                }
                val statuses = checker.checkApps(selected)
                val updatedMap = _uiState.value.statusMap.toMutableMap().apply { putAll(statuses) }
                val health = checker.checkConnectionHealth()
                appendLogs(logs)
                _uiState.value = _uiState.value.copy(
                    isFixing = false,
                    fixProgress = 1f,
                    fixCurrentApp = "",
                    selectedPkgs = emptySet(),
                    statusMap = updatedMap,
                    health = health,
                    bannerMessage = "Đã tối ưu thông báo cho ${selected.size} ứng dụng!",
                    bannerIsError = false,
                )
            }
        }
    }

    fun restoreSelected() {
        if (!requirePrivilege()) return
        val selected = _uiState.value.selectedPkgs.toList()
        if (selected.isEmpty()) return

        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isFixing = true,
                fixProgress = 0.1f,
                fixCurrentApp = "Đang hoàn tác cài đặt...",
            )
            withContext(Dispatchers.IO) {
                val logs = mutableListOf<FixLogEntry>()
                selected.forEachIndexed { idx, pkg ->
                    val label = _uiState.value.allApps.find { it.packageName == pkg }?.label ?: pkg
                    _uiState.value = _uiState.value.copy(
                        fixProgress = ((idx + 1).toFloat() / selected.size).coerceIn(0.1f, 0.9f),
                        fixCurrentApp = "Hoàn tác $label (${idx + 1}/${selected.size})",
                    )
                    logs += fixEngine.restoreAll(pkg, label)
                }
                val statuses = checker.checkApps(selected)
                val updatedMap = _uiState.value.statusMap.toMutableMap().apply { putAll(statuses) }
                val health = checker.checkConnectionHealth()
                appendLogs(logs)
                _uiState.value = _uiState.value.copy(
                    isFixing = false,
                    fixProgress = 1f,
                    fixCurrentApp = "",
                    selectedPkgs = emptySet(),
                    statusMap = updatedMap,
                    health = health,
                    bannerMessage = "Đã khôi phục mặc định cho ${selected.size} ứng dụng.",
                    bannerIsError = false,
                )
            }
        }
    }

    private fun requirePrivilege(): Boolean {
        if (shell.hasPrivilege) return true
        requestShizukuPermission()
        return false
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = AppListViewModel(container) as T
    }
}
