package com.airbattery.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothConnected
import androidx.compose.material.icons.rounded.BluetoothDisabled
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.LocationSearching
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PhoneInTalk
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.airbattery.app.battery.BatteryDrainEstimator
import com.airbattery.app.bluetooth.aap.AapAncMode
import com.airbattery.app.bluetooth.aap.AapConnectionState
import com.airbattery.app.model.AirPodsStatus
import com.airbattery.app.model.AirPodsUiState
import com.airbattery.app.model.AutoConnectMode
import com.airbattery.app.model.BatterySource
import com.airbattery.app.model.CallStateKind
import com.airbattery.app.model.EarDetectionMode
import com.airbattery.app.model.EarDetectionSpeed
import com.airbattery.app.model.FinderChannel
import com.airbattery.app.model.MicSide
import com.airbattery.app.model.ModelFilterMode
import com.airbattery.app.model.PairedBluetoothDevice
import com.airbattery.app.model.RingingSinglePressAction
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private enum class AppTab(val label: String, val icon: ImageVector) {
    BATTERY("Pin", Icons.Rounded.Headphones),
    FEATURES("Tính năng", Icons.Rounded.AutoAwesome),
    CALLS("Cuộc gọi", Icons.Rounded.Call),
    FINDER("Tìm", Icons.Rounded.LocationSearching)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AirPodsScreen(
    uiState: AirPodsUiState,
    onRequestBluetoothPermissions: () -> Unit,
    onRequestPhonePermissions: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onOpenNotificationListenerSettings: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onOpenBluetoothSettings: () -> Unit,
    onOpenLocationSettings: () -> Unit,
    onOpenSoundSettings: () -> Unit,
    onOpenBatteryOptimizationSettings: () -> Unit,
    onOpenDeveloperSettings: () -> Unit,
    onRefresh: () -> Unit,
    onSelectDevice: (String?) -> Unit,
    onToggleService: (Boolean) -> Unit,
    onLidPopupToggle: (Boolean) -> Unit,
    onShowPopupPreview: () -> Unit,
    onEarDetectionModeChange: (EarDetectionMode) -> Unit,
    onEarDetectionSpeedChange: (EarDetectionSpeed) -> Unit,
    onAutoTryAapToggle: (Boolean) -> Unit,
    onAnnounceNotificationsToggle: (Boolean) -> Unit,
    onAnnounceOnlyInEarToggle: (Boolean) -> Unit,
    onSpeakTest: () -> Unit,
    onAutoRouteCallToggle: (Boolean) -> Unit,
    onStemButtonCallToggle: (Boolean) -> Unit,
    onRingingSingleActionChange: (RingingSinglePressAction) -> Unit,
    onAnnounceCallerToggle: (Boolean) -> Unit,
    onRunHfpTest: () -> Unit,
    onManualCallAction: (Boolean) -> Unit,
    onStartFinder: (FinderChannel) -> Unit,
    onStopFinder: () -> Unit,
    onFilterChange: (ModelFilterMode) -> Unit,
    onMinRssiChange: (Int) -> Unit,
    onClearCache: () -> Unit,
    onSetAncMode: (AapAncMode) -> Unit,
    onReconnectAap: () -> Unit,
    onStrict07FilterToggle: (Boolean) -> Unit,
    onOpenPodsBatchingToggle: (Boolean) -> Unit,
    onOpenXiaomiBluetoothSettings: () -> Unit,
    onScreenAwareFastScanToggle: (Boolean) -> Unit,
    onAutoConnectModeChange: (AutoConnectMode) -> Unit,
    onLowBatteryAlertToggle: (Boolean) -> Unit,
    onFullChargeAlertToggle: (Boolean) -> Unit,
    onAutoStartOnBootToggle: (Boolean) -> Unit
) {
    var selectedTabIndex by remember { mutableIntStateOf(0) }
    var showDevicePicker by remember { mutableStateOf(false) }
    var showDiagnostics by remember { mutableStateOf(false) }
    val tabs = AppTab.entries

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "AirPods Companion",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = when {
                                !uiState.hasBluetoothPermissions -> "Cần cấp quyền Bluetooth"
                                !uiState.isBluetoothEnabled -> "Bluetooth đang tắt"
                                uiState.isScanning -> "Đang lắng nghe tín hiệu BLE…"
                                else -> "Sẵn sàng"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onRefresh) {
                        Icon(imageVector = Icons.Rounded.Refresh, contentDescription = "Làm mới")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        bottomBar = {
            NavigationBar {
                tabs.forEachIndexed { index, tab ->
                    NavigationBarItem(
                        selected = selectedTabIndex == index,
                        onClick = { selectedTabIndex = index },
                        icon = { Icon(imageVector = tab.icon, contentDescription = tab.label) },
                        label = { Text(tab.label) }
                    )
                }
            }
        }
    ) { innerPadding ->
        when (tabs[selectedTabIndex]) {
            AppTab.BATTERY -> BatteryTabContent(
                uiState = uiState,
                innerPadding = innerPadding,
                showDiagnostics = showDiagnostics,
                onToggleDiagnostics = { showDiagnostics = !showDiagnostics },
                onRequestPermissions = onRequestBluetoothPermissions,
                onOpenAppSettings = onOpenAppSettings,
                onOpenBluetoothSettings = onOpenBluetoothSettings,
                onOpenLocationSettings = onOpenLocationSettings,
                onPickDevice = { showDevicePicker = true },
                onShowPopupPreview = onShowPopupPreview,
                onClearCache = onClearCache,
                onSetAncMode = onSetAncMode,
                onReconnectAap = onReconnectAap,
                onStrict07FilterToggle = onStrict07FilterToggle,
                onOpenPodsBatchingToggle = onOpenPodsBatchingToggle,
                onOpenXiaomiBluetoothSettings = onOpenXiaomiBluetoothSettings,
                onAutoTryAapToggle = onAutoTryAapToggle
            )

            AppTab.FEATURES -> FeaturesTabContent(
                uiState = uiState,
                innerPadding = innerPadding,
                onRequestBluetoothPermissions = onRequestBluetoothPermissions,
                onOpenOverlaySettings = onOpenOverlaySettings,
                onOpenNotificationListenerSettings = onOpenNotificationListenerSettings,
                onOpenBluetoothSettings = onOpenBluetoothSettings,
                onOpenSoundSettings = onOpenSoundSettings,
                onOpenBatteryOptimizationSettings = onOpenBatteryOptimizationSettings,
                onOpenDeveloperSettings = onOpenDeveloperSettings,
                onToggleService = onToggleService,
                onLidPopupToggle = onLidPopupToggle,
                onShowPopupPreview = onShowPopupPreview,
                onEarDetectionModeChange = onEarDetectionModeChange,
                onEarDetectionSpeedChange = onEarDetectionSpeedChange,
                onAnnounceNotificationsToggle = onAnnounceNotificationsToggle,
                onAnnounceOnlyInEarToggle = onAnnounceOnlyInEarToggle,
                onSpeakTest = onSpeakTest,
                onScreenAwareFastScanToggle = onScreenAwareFastScanToggle,
                onAutoConnectModeChange = onAutoConnectModeChange,
                onLowBatteryAlertToggle = onLowBatteryAlertToggle,
                onFullChargeAlertToggle = onFullChargeAlertToggle,
                onAutoStartOnBootToggle = onAutoStartOnBootToggle
            )

            AppTab.CALLS -> CallsTabContent(
                uiState = uiState,
                innerPadding = innerPadding,
                onRequestPhonePermissions = onRequestPhonePermissions,
                onOpenNotificationListenerSettings = onOpenNotificationListenerSettings,
                onOpenBluetoothSettings = onOpenBluetoothSettings,
                onAutoRouteCallToggle = onAutoRouteCallToggle,
                onStemButtonCallToggle = onStemButtonCallToggle,
                onRingingSingleActionChange = onRingingSingleActionChange,
                onAnnounceCallerToggle = onAnnounceCallerToggle,
                onRunHfpTest = onRunHfpTest,
                onManualCallAction = onManualCallAction
            )

            AppTab.FINDER -> FinderTabContent(
                uiState = uiState,
                innerPadding = innerPadding,
                onStartFinder = onStartFinder,
                onStopFinder = onStopFinder,
                onFilterChange = onFilterChange,
                onMinRssiChange = onMinRssiChange,
                onPickDevice = { showDevicePicker = true }
            )
        }
    }

    if (showDevicePicker) {
        PairedDevicePickerDialog(
            devices = uiState.pairedDevices,
            selectedAddress = uiState.selectedDeviceAddress,
            onSelect = { address ->
                onSelectDevice(address)
                showDevicePicker = false
            },
            onDismiss = { showDevicePicker = false }
        )
    }
}

@Composable
private fun BatteryTabContent(
    uiState: AirPodsUiState,
    innerPadding: PaddingValues,
    showDiagnostics: Boolean,
    onToggleDiagnostics: () -> Unit,
    onRequestPermissions: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onOpenBluetoothSettings: () -> Unit,
    onOpenLocationSettings: () -> Unit,
    onPickDevice: () -> Unit,
    onShowPopupPreview: () -> Unit,
    onClearCache: () -> Unit,
    onSetAncMode: (AapAncMode) -> Unit,
    onReconnectAap: () -> Unit,
    onStrict07FilterToggle: (Boolean) -> Unit,
    onOpenPodsBatchingToggle: (Boolean) -> Unit,
    onOpenXiaomiBluetoothSettings: () -> Unit,
    onAutoTryAapToggle: (Boolean) -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(innerPadding),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (!uiState.hasBluetoothPermissions || !uiState.hasLocationPermission) {
            item {
                PermissionBannerCard(
                    title = "Cần cấp quyền Bluetooth & Vị trí chính xác",
                    body = "Android 16 tự động chặn gói tin BLE của Apple (0x004C) nếu ứng dụng không có quyền Vị trí chính xác. Ứng dụng không gửi vị trí đi đâu, chỉ dùng để đọc % pin AirPods.",
                    onRequest = onRequestPermissions,
                    onOpenSettings = onOpenAppSettings
                )
            }
        }

        if (uiState.hasLocationPermission && !uiState.isLocationEnabled) {
            item {
                LocationOffCard(onOpenLocationSettings = onOpenLocationSettings)
            }
        }

        if (uiState.hasBluetoothPermissions && !uiState.isBluetoothEnabled) {
            item {
                BluetoothOffCard(onOpenBluetoothSettings = onOpenBluetoothSettings)
            }
        }

        uiState.errorMessage?.let { error ->
            item { ErrorCard(message = error) }
        }

        item {
            DeviceHeaderCard(uiState = uiState, onPickDevice = onPickDevice)
        }

        item {
            BatteryGrid(
                status = uiState.activeStatus,
                hfpFallbackBattery = uiState.hfpFallbackBattery,
                estimatedMinutesLeft = uiState.estimatedMinutesLeft,
                estimatedMinutesRight = uiState.estimatedMinutesRight,
                isEstimateCharging = uiState.isEstimateCharging
            )
        }

        if (uiState.activeStatus == null && uiState.nearbyFindMyDetected) {
            item {
                FindMyGuidanceCard(
                    rssi = uiState.nearbyFindMyRssi,
                    useOpenPodsBatching = uiState.useOpenPodsBatching,
                    isXiaomiBluetoothAddonEnabled = uiState.isXiaomiBluetoothAddonEnabled,
                    onToggleOpenPodsBatching = { onOpenPodsBatchingToggle(!uiState.useOpenPodsBatching) },
                    onOpenXiaomiBluetoothSettings = onOpenXiaomiBluetoothSettings
                )
            }
        }

        if (uiState.aapConnectionState == AapConnectionState.CONNECTED) {
            item {
                AncControlCard(
                    currentMode = uiState.ancMode,
                    onSelectMode = onSetAncMode
                )
            }
        }

        item {
            OutlinedButton(
                onClick = onShowPopupPreview,
                enabled = uiState.hasOverlayPermission,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(imageVector = Icons.Rounded.Layers, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    if (uiState.hasOverlayPermission) "Xem thử Popup mở nắp kiểu iPhone"
                    else "Cấp quyền Hiển thị trên ứng dụng khác ở tab Tính năng"
                )
            }
        }

        item {
            DiagnosticsCard(
                uiState = uiState,
                expanded = showDiagnostics,
                onToggleExpanded = onToggleDiagnostics,
                onClearCache = onClearCache,
                onReconnectAap = onReconnectAap,
                onStrict07FilterToggle = onStrict07FilterToggle,
                onOpenPodsBatchingToggle = onOpenPodsBatchingToggle,
                onAutoTryAapToggle = onAutoTryAapToggle
            )
        }

        item { UsageTipCard() }
    }
}

@Composable
private fun FeaturesTabContent(
    uiState: AirPodsUiState,
    innerPadding: PaddingValues,
    onRequestBluetoothPermissions: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onOpenNotificationListenerSettings: () -> Unit,
    onOpenBluetoothSettings: () -> Unit,
    onOpenSoundSettings: () -> Unit,
    onOpenBatteryOptimizationSettings: () -> Unit,
    onOpenDeveloperSettings: () -> Unit,
    onToggleService: (Boolean) -> Unit,
    onLidPopupToggle: (Boolean) -> Unit,
    onShowPopupPreview: () -> Unit,
    onEarDetectionModeChange: (EarDetectionMode) -> Unit,
    onEarDetectionSpeedChange: (EarDetectionSpeed) -> Unit,
    onAnnounceNotificationsToggle: (Boolean) -> Unit,
    onAnnounceOnlyInEarToggle: (Boolean) -> Unit,
    onSpeakTest: () -> Unit,
    onScreenAwareFastScanToggle: (Boolean) -> Unit,
    onAutoConnectModeChange: (AutoConnectMode) -> Unit,
    onLowBatteryAlertToggle: (Boolean) -> Unit,
    onFullChargeAlertToggle: (Boolean) -> Unit,
    onAutoStartOnBootToggle: (Boolean) -> Unit
) {
    val features = uiState.features
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(innerPadding),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. iPhone-style Popup Overlay
        item {
            FeatureCard(
                icon = Icons.Rounded.Layers,
                title = "Popup mở nắp kiểu iPhone",
                subtitle = "Tự động hiện thẻ pin nổi khi mở nắp hộp sạc hoặc vừa kết nối AirPods."
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (uiState.hasOverlayPermission) "Đã cấp quyền hiển thị nổi"
                        else "Chưa cấp quyền hiển thị trên ứng dụng khác",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (uiState.hasOverlayPermission) MaterialTheme.colorScheme.secondary
                        else MaterialTheme.colorScheme.error,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(checked = features.lidPopupEnabled, onCheckedChange = onLidPopupToggle)
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!uiState.hasOverlayPermission) {
                        Button(onClick = onOpenOverlaySettings) {
                            Text("Cấp quyền nổi")
                        }
                    }
                    OutlinedButton(
                        onClick = onShowPopupPreview,
                        enabled = uiState.hasOverlayPermission
                    ) {
                        Text("Xem thử Popup")
                    }
                }
            }
        }

        // 2. Automatic Ear Detection
        item {
            FeatureCard(
                icon = Icons.Rounded.Hearing,
                title = "Tự dừng / phát khi tháo tai nghe",
                subtitle = "Đọc cảm biến trong tai từ AirPods để tự động Tạm dừng nhạc khi tháo ra và Phát tiếp khi đeo lại."
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = features.earDetectionMode == EarDetectionMode.OFF,
                            onClick = { onEarDetectionModeChange(EarDetectionMode.OFF) },
                            label = { Text("Tắt") }
                        )
                        FilterChip(
                            selected = features.earDetectionMode == EarDetectionMode.PAUSE_ON_ONE_REMOVED,
                            onClick = { onEarDetectionModeChange(EarDetectionMode.PAUSE_ON_ONE_REMOVED) },
                            label = { Text("Tháo 1 tai") }
                        )
                        FilterChip(
                            selected = features.earDetectionMode == EarDetectionMode.PAUSE_ON_BOTH_REMOVED,
                            onClick = { onEarDetectionModeChange(EarDetectionMode.PAUSE_ON_BOTH_REMOVED) },
                            label = { Text("Tháo 2 tai") }
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Tốc độ phản hồi tháo / đeo tai:",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium
                    )
                    val speedRows = EarDetectionSpeed.entries.chunked(2)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        speedRows.forEach { rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                rowItems.forEach { speed ->
                                    FilterChip(
                                        selected = features.earDetectionSpeed == speed,
                                        onClick = { onEarDetectionSpeedChange(speed) },
                                        label = { Text(speed.label, maxLines = 1) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                    Text(
                        text = "Ưu tiên điều khiển trực tiếp qua MediaSession (giảm trễ Play/Pause tối đa khi bật Truy cập thông báo). Tự bỏ qua khi đang gọi điện.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // 2b. HyperOS / Android 16 Audio & Background Latency Optimizer
        item {
            FeatureCard(
                icon = Icons.Rounded.GraphicEq,
                title = "Giảm độ trễ âm thanh & nền (HyperOS)",
                subtitle = "Phím tắt chỉnh nhanh các thiết lập giúp giảm trễ tiếng khi xem video/chơi game và nhận gói pin BLE tức thì."
            ) {
                StatusPill(
                    text = if (uiState.isBatteryOptimizationIgnored) "Pin nền: Không hạn chế (Nhanh)"
                    else "Pin nền: Đang bị hạn chế",
                    active = uiState.isBatteryOptimizationIgnored
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "• Vào Bluetooth → mũi tên cạnh AirPods → thử bật/tắt AAC để chọn codec ít trễ nhất.\n" +
                        "• Vào Âm thanh → tắt Dolby Atmos / Mi Sound / EQ (giảm thêm 40–80 ms).\n" +
                        "• Tắt giới hạn pin nền & khóa app ở đa nhiệm để không bị HyperOS ngủ đông.\n" +
                        "• Giới hạn phần cứng AirPods trên Android (AAC/SBC): tối thiểu ~130–180 ms.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onOpenBluetoothSettings,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Bluetooth (AAC)", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = onOpenSoundSettings,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Âm thanh (EQ)", maxLines = 1)
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onOpenBatteryOptimizationSettings,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Pin không hạn chế", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = onOpenDeveloperSettings,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Nhà phát triển", maxLines = 1)
                    }
                }
            }
        }

        // 3. Announce Notifications (Siri-like TTS)
        item {
            FeatureCard(
                icon = Icons.Rounded.RecordVoiceOver,
                title = "Đọc thông báo qua tai nghe",
                subtitle = "Đọc tin nhắn và thông báo mới bằng giọng nói tiếng Việt khi đeo AirPods (tự giảm âm lượng nhạc khi đọc)."
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (uiState.hasNotificationListenerAccess) "Đã bật Truy cập thông báo"
                        else "Cần bật Truy cập thông báo",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (uiState.hasNotificationListenerAccess) MaterialTheme.colorScheme.secondary
                        else MaterialTheme.colorScheme.error,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = features.announceNotificationsEnabled,
                        onCheckedChange = onAnnounceNotificationsToggle
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Chỉ đọc khi đang đeo tai nghe", style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = features.announceOnlyWhenInEar,
                        onCheckedChange = onAnnounceOnlyInEarToggle
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!uiState.hasNotificationListenerAccess) {
                        Button(onClick = onOpenNotificationListenerSettings) {
                            Text("Bật truy cập TB")
                        }
                    }
                    OutlinedButton(onClick = onSpeakTest) {
                        Icon(imageVector = Icons.Rounded.VolumeUp, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Đọc thử")
                    }
                }
            }
        }

        // 2c. CAPod AutoConnect Smart Nudge
        item {
            FeatureCard(
                icon = Icons.Rounded.BluetoothConnected,
                title = "Tự động kết nối (CAPod AutoConnect)",
                subtitle = "Thử gửi lệnh kết nối A2DP/HFP khi thấy tín hiệu BLE của AirPods (có giữ yên 30s khi bạn chuyển sang máy khác)."
            ) {
                val modeRows = AutoConnectMode.entries.chunked(2)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    modeRows.forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            rowItems.forEach { mode ->
                                FilterChip(
                                    selected = features.autoConnectMode == mode,
                                    onClick = { onAutoConnectModeChange(mode) },
                                    label = { Text(mode.label, maxLines = 1) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
                uiState.lastAutoConnectNote?.let { note ->
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        // 2d. Smart Battery Alerts (CAPod)
        item {
            FeatureCard(
                icon = Icons.Rounded.BatteryAlert,
                title = "Cảnh báo pin thông minh",
                subtitle = "Nhắc nhở một lần (không spam) khi tai nghe hoặc hộp sạc sắp hết pin hoặc vừa sạc đầy."
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Cảnh báo pin yếu (≤ 20%)", style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = features.lowBatteryAlertEnabled,
                        onCheckedChange = onLowBatteryAlertToggle
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Thông báo khi sạc đầy (100%)", style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = features.fullChargeAlertEnabled,
                        onCheckedChange = onFullChargeAlertToggle
                    )
                }
            }
        }

        // 4. Background Notification Monitor
        item {
            FeatureCard(
                icon = Icons.Rounded.NotificationsActive,
                title = "Theo dõi nền & thanh thông báo",
                subtitle = "Hiển thị % pin liên tục trên thanh thông báo (Android 16 connectedDevice Foreground Service)."
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (uiState.isServiceRunning) "Đang chạy nền" else "Đang tắt",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    Switch(
                        checked = uiState.isServiceRunning,
                        enabled = uiState.hasBluetoothPermissions,
                        onCheckedChange = onToggleService
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Quét siêu nhanh khi màn hình bật",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = features.screenAwareFastScan,
                        onCheckedChange = onScreenAwareFastScanToggle
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Tự chạy nền khi khởi động lại máy",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = features.autoStartOnBoot,
                        onCheckedChange = onAutoStartOnBootToggle
                    )
                }
                if (uiState.hasBluetoothPermissions && !uiState.hasNotificationPermission) {
                    TextButton(onClick = onRequestBluetoothPermissions) {
                        Text("Cấp quyền Thông báo để hiện trên thanh trạng thái")
                    }
                }
            }
        }
    }
}

@Composable
private fun CallsTabContent(
    uiState: AirPodsUiState,
    innerPadding: PaddingValues,
    onRequestPhonePermissions: () -> Unit,
    onOpenNotificationListenerSettings: () -> Unit,
    onOpenBluetoothSettings: () -> Unit,
    onAutoRouteCallToggle: (Boolean) -> Unit,
    onStemButtonCallToggle: (Boolean) -> Unit,
    onRingingSingleActionChange: (RingingSinglePressAction) -> Unit,
    onAnnounceCallerToggle: (Boolean) -> Unit,
    onRunHfpTest: () -> Unit,
    onManualCallAction: (Boolean) -> Unit
) {
    val features = uiState.features
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(innerPadding),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (!uiState.hasPhonePermissions) {
            item {
                PermissionBannerCard(
                    title = "Cần cấp quyền Điện thoại",
                    body = "Để theo dõi cuộc gọi đến và nhận/từ chối/kết thúc cuộc gọi bằng nút bóp 2 bên tai nghe, hãy cấp quyền READ_PHONE_STATE và ANSWER_PHONE_CALLS.",
                    onRequest = onRequestPhonePermissions,
                    onOpenSettings = null
                )
            }
        }

        // HFP Voice Call Status Card
        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer
                )
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.PhoneInTalk,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(28.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Nghe gọi qua AirPods (HFP)",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = when {
                                    uiState.isHfpCallProfileConnected -> "Loa thoại & Mic AirPods đang sẵn sàng"
                                    else -> "Chưa thấy cấu hình Cuộc gọi (HFP) kết nối"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    val callText = when (uiState.callState) {
                        CallStateKind.IDLE -> "Trạng thái: Đang rảnh"
                        CallStateKind.RINGING -> "Trạng thái: Có cuộc gọi đến!"
                        CallStateKind.OFFHOOK -> "Trạng thái: Đang trong cuộc gọi"
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatusPill(text = callText, active = uiState.callState != CallStateKind.IDLE)
                        if (uiState.isCallAudioRoutedToAirPods) {
                            StatusPill(text = "Đã chuyển tiếng", active = true)
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onRunHfpTest) {
                            Icon(imageVector = Icons.Rounded.GraphicEq, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Thử loa thoại")
                        }
                        if (!uiState.isHfpCallProfileConnected) {
                            OutlinedButton(onClick = onOpenBluetoothSettings) {
                                Text("Mở Bluetooth")
                            }
                        }
                    }

                    uiState.lastCallActionNote?.let { note ->
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = note,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }
        }

        // Auto-routing & Caller announcement
        item {
            FeatureCard(
                icon = Icons.Rounded.Call,
                title = "Tự động chuyển âm thanh cuộc gọi",
                subtitle = "Tự chuyển loa thoại & mic sang AirPods khi có cuộc gọi đến hoặc đang gọi (API Android 16 setCommunicationDevice)."
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Tự chuyển sang AirPods", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = features.autoRouteCallAudio, onCheckedChange = onAutoRouteCallToggle)
                }
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Đọc tên người gọi đến", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = features.announceCallerEnabled, onCheckedChange = onAnnounceCallerToggle)
                }
                if (!uiState.hasNotificationListenerAccess) {
                    TextButton(onClick = onOpenNotificationListenerSettings) {
                        Text("Bật Truy cập thông báo để đọc tên người gọi & hỗ trợ Zalo/Messenger")
                    }
                }
            }
        }

        // Stem Button Call Control (Both Left & Right earbuds)
        item {
            FeatureCard(
                icon = Icons.Rounded.Headphones,
                title = "Tắt / từ chối cuộc gọi bằng nút 2 bên tai",
                subtitle = "Bắt sự kiện bóp thân tai nghe trái hoặc phải qua MediaSession + hỗ trợ cả cuộc gọi thường và Zalo/Messenger/WhatsApp/Telegram."
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Bật điều khiển cuộc gọi 2 bên tai", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = features.stemButtonCallControl, onCheckedChange = onStemButtonCallToggle)
                }
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Khi có cuộc gọi đến, bóp 1 lần:",
                    style = MaterialTheme.typography.labelLarge
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = features.ringingSinglePressAction == RingingSinglePressAction.ANSWER_CALL,
                        onClick = { onRingingSingleActionChange(RingingSinglePressAction.ANSWER_CALL) },
                        label = { Text("Nhận cuộc gọi") }
                    )
                    FilterChip(
                        selected = features.ringingSinglePressAction == RingingSinglePressAction.REJECT_CALL,
                        onClick = { onRingingSingleActionChange(RingingSinglePressAction.REJECT_CALL) },
                        label = { Text("Từ chối ngay") }
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))
                HorizontalDivider()
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "• Bóp 1 lần (đang gọi): Kết thúc cuộc gọi\n" +
                        "• Bóp 2 lần (có cuộc gọi đến): Từ chối cuộc gọi\n" +
                        "• Hoạt động trên cả tai Trái lẫn tai Phải",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { onManualCallAction(true) }) {
                        Icon(imageVector = Icons.Rounded.Call, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Thử Nhận")
                    }
                    OutlinedButton(
                        onClick = { onManualCallAction(false) },
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        )
                    ) {
                        Icon(imageVector = Icons.Rounded.CallEnd, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Thử Tắt/Từ chối")
                    }
                }
            }
        }

        // Honest Android 16 note
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                )
            ) {
                Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.Top) {
                    Icon(
                        imageVector = Icons.Rounded.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Lưu ý Android 16: Khi bạn kết nối AirPods, hệ thống Android vốn đã hỗ trợ bóp thân tai nghe trái/phải chuẩn HFP cho cuộc gọi thường (bóp 1 lần nhận/kết thúc, bóp 2 lần từ chối). Phần mềm này bổ sung tự chuyển loa thoại, đọc tên người gọi và nhấn nút Nhận/Từ chối cho cả ứng dụng VoIP (Zalo, Messenger, WhatsApp) thông qua quyền Truy cập thông báo. Một số ROM hãng có thể hạn chế lệnh ngắt cuộc gọi Telecom từ app bên thứ ba.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun FinderTabContent(
    uiState: AirPodsUiState,
    innerPadding: PaddingValues,
    onStartFinder: (FinderChannel) -> Unit,
    onStopFinder: () -> Unit,
    onFilterChange: (ModelFilterMode) -> Unit,
    onMinRssiChange: (Int) -> Unit,
    onPickDevice: () -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(innerPadding),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // BLE Proximity Radar
        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                )
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.LocationSearching,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Radar khoảng cách BLE",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = uiState.proximityLabel,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = uiState.smoothedRssi?.let { "Tín hiệu làm mượt: $it dBm (độ gần ${uiState.proximityPercent}%)" }
                            ?: "Chưa nhận được gói tin BLE từ AirPods",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    LinearProgressIndicator(
                        progress = { uiState.proximityPercent / 100f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(10.dp)
                            .clip(RoundedCornerShape(5.dp)),
                        strokeCap = StrokeCap.Round
                    )
                }
            }
        }

        // Play Finding Sound (L / R / Both)
        item {
            FeatureCard(
                icon = Icons.Rounded.VolumeUp,
                title = "Phát âm thanh tìm AirPods",
                subtitle = "Phát tiếng bíp tần số cao riêng biệt từng bên để tìm tai nghe bị rơi. Vui lòng tháo tai nghe khỏi tai trước khi bấm!"
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FinderChannelButton(
                        label = "Tai trái",
                        active = uiState.activeFinderChannel == FinderChannel.LEFT,
                        onClick = { onStartFinder(FinderChannel.LEFT) },
                        modifier = Modifier.weight(1f)
                    )
                    FinderChannelButton(
                        label = "Tai phải",
                        active = uiState.activeFinderChannel == FinderChannel.RIGHT,
                        onClick = { onStartFinder(FinderChannel.RIGHT) },
                        modifier = Modifier.weight(1f)
                    )
                    FinderChannelButton(
                        label = "Cả 2 tai",
                        active = uiState.activeFinderChannel == FinderChannel.BOTH,
                        onClick = { onStartFinder(FinderChannel.BOTH) },
                        modifier = Modifier.weight(1f)
                    )
                }

                if (uiState.activeFinderChannel != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Button(
                        onClick = onStopFinder,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error
                        )
                    ) {
                        Icon(imageVector = Icons.Rounded.Stop, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Dừng âm thanh tìm kiếm")
                    }
                }
            }
        }

        // BLE Filter & Device Selection
        item {
            FilterAndSensitivityCard(
                modelFilter = uiState.modelFilter,
                minRssi = uiState.minRssi,
                onFilterChange = onFilterChange,
                onMinRssiChange = onMinRssiChange
            )
        }

        item {
            OutlinedButton(
                onClick = onPickDevice,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(imageVector = Icons.Rounded.Bluetooth, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Chọn thiết bị Bluetooth đã ghép nối")
            }
        }
    }
}

@Composable
private fun FinderChannelButton(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (active) {
        Button(onClick = onClick, modifier = modifier) {
            Text(label, maxLines = 1)
        }
    } else {
        OutlinedButton(onClick = onClick, modifier = modifier) {
            Text(label, maxLines = 1)
        }
    }
}

@Composable
private fun FeatureCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    content: @Composable () -> Unit
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(imageVector = icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(12.dp))
            content()
        }
    }
}

@Composable
private fun PermissionBannerCard(
    title: String,
    body: String,
    onRequest: () -> Unit,
    onOpenSettings: (() -> Unit)?
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer
        ),
        shape = RoundedCornerShape(20.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.BluetoothDisabled,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onErrorContainer
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
            Spacer(modifier = Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onRequest) {
                    Text("Cấp quyền")
                }
                if (onOpenSettings != null) {
                    OutlinedButton(onClick = onOpenSettings) {
                        Icon(imageVector = Icons.Rounded.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Cài đặt")
                    }
                }
            }
        }
    }
}

@Composable
private fun LocationOffCard(onOpenLocationSettings: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer
        ),
        shape = RoundedCornerShape(20.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Vị trí (GPS) đang tắt",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onTertiaryContainer
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Android 16 cần bật Vị trí hệ thống để trả về gói tin BLE pin AirPods.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onTertiaryContainer
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Button(onClick = onOpenLocationSettings) {
                Text("Bật Vị trí")
            }
        }
    }
}

@Composable
private fun BluetoothOffCard(onOpenBluetoothSettings: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer
        ),
        shape = RoundedCornerShape(20.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Bluetooth đang tắt",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onTertiaryContainer
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Hãy bật Bluetooth và kết nối AirPods Pro của bạn.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onTertiaryContainer
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Button(onClick = onOpenBluetoothSettings) {
                Text("Mở Bluetooth")
            }
        }
    }
}

@Composable
private fun ErrorCard(message: String) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        ),
        shape = RoundedCornerShape(16.dp)
    ) {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Rounded.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun DeviceHeaderCard(
    uiState: AirPodsUiState,
    onPickDevice: () -> Unit
) {
    val paired = uiState.selectedOrConnectedAirPods
    val status = uiState.activeStatus
    val displayName = paired?.name ?: status?.model?.displayName ?: "Chưa chọn AirPods"
    val modelSubtitle = status?.model?.displayName ?: if (paired != null) {
        paired.address
    } else {
        "Kết nối AirPods qua Bluetooth rồi mở nắp hộp sạc"
    }

    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer
        )
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Headphones,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(30.dp)
                    )
                }
                Spacer(modifier = Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = displayName,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = modelSubtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StatusPill(
                        text = if (uiState.isClassicConnected) "Đã kết nối BT" else "Chưa kết nối BT",
                        active = uiState.isClassicConnected
                    )
                    if (status != null) {
                        StatusPill(
                            text = status.batterySource.badgeLabel,
                            active = status.batterySource == BatterySource.AAP_L2CAP
                        )
                    } else if (uiState.aapConnectionState == AapConnectionState.CONNECTING) {
                        StatusPill(text = "Đang nối AAP…", active = false)
                    }
                }
                TextButton(onClick = onPickDevice) {
                    Text("Chọn thiết bị")
                }
            }
        }
    }
}

@Composable
private fun StatusPill(text: String, active: Boolean) {
    val bg = if (active) {
        MaterialTheme.colorScheme.secondary.copy(alpha = 0.18f)
    } else {
        MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.10f)
    }
    val fg = if (active) {
        MaterialTheme.colorScheme.secondary
    } else {
        MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f)
    }
    Surface(color = bg, shape = RoundedCornerShape(50)) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = fg
        )
    }
}

@Composable
private fun BatteryGrid(
    status: AirPodsStatus?,
    hfpFallbackBattery: Int?,
    estimatedMinutesLeft: Int? = null,
    estimatedMinutesRight: Int? = null,
    isEstimateCharging: Boolean = false
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            BatteryItemCard(
                title = "Tai trái",
                levelPercent = status?.left?.levelPercent,
                isCharging = status?.left?.isCharging == true,
                isInEar = status?.left?.isInEar == true,
                isActiveMic = status?.activeMicSide == MicSide.LEFT,
                isCached = false,
                modifier = Modifier.weight(1f)
            )
            BatteryItemCard(
                title = "Tai phải",
                levelPercent = status?.right?.levelPercent,
                isCharging = status?.right?.isCharging == true,
                isInEar = status?.right?.isInEar == true,
                isActiveMic = status?.activeMicSide == MicSide.RIGHT,
                isCached = false,
                modifier = Modifier.weight(1f)
            )
            BatteryItemCard(
                title = "Hộp sạc",
                levelPercent = status?.caseBattery?.levelPercent,
                isCharging = status?.caseBattery?.isCharging == true,
                isInEar = false,
                isActiveMic = false,
                isCached = status?.caseBattery?.isCached == true,
                modifier = Modifier.weight(1f)
            )
        }

        if (status != null && (estimatedMinutesLeft != null || estimatedMinutesRight != null)) {
            val parts = buildList {
                estimatedMinutesLeft?.let { add("Trái ${BatteryDrainEstimator.formatVietnameseDuration(it)}") }
                estimatedMinutesRight?.let { add("Phải ${BatteryDrainEstimator.formatVietnameseDuration(it)}") }
            }
            val prefix = if (isEstimateCharging) "Ước tính sạc đầy: " else "Ước tính còn lại: "
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Timer,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = prefix + parts.joinToString(" • "),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }
        }

        if (status == null && hfpFallbackBattery != null) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Bluetooth,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Pin chung qua Bluetooth HFP: $hfpFallbackBattery% (Mở nắp hộp gần điện thoại để đọc riêng L / R / Hộp sạc)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }
        }
    }
}

@Composable
private fun BatteryItemCard(
    title: String,
    levelPercent: Int?,
    isCharging: Boolean,
    isInEar: Boolean,
    isActiveMic: Boolean,
    isCached: Boolean,
    modifier: Modifier = Modifier
) {
    val barColor = when {
        levelPercent == null -> MaterialTheme.colorScheme.outlineVariant
        isCharging -> Color(0xFF2E7D32)
        levelPercent <= 20 -> Color(0xFFD32F2F)
        levelPercent <= 40 -> Color(0xFFED6C02)
        else -> Color(0xFF2E7D32)
    }

    Card(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = if (isCharging) Icons.Rounded.BatteryChargingFull else Icons.Rounded.BatteryStd,
                contentDescription = null,
                tint = barColor,
                modifier = Modifier.size(28.dp)
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = levelPercent?.let { "$it%" } ?: "--",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { (levelPercent ?: 0).coerceIn(0, 100) / 100f },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp)),
                color = barColor,
                trackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                strokeCap = StrokeCap.Round
            )
            Spacer(modifier = Modifier.height(8.dp))

            when {
                isCharging -> BadgeRow(icon = Icons.Rounded.Bolt, label = "Đang sạc", color = Color(0xFF2E7D32))
                isInEar -> BadgeRow(icon = Icons.Rounded.Hearing, label = "Trong tai", color = MaterialTheme.colorScheme.primary)
                isCached && levelPercent != null -> Text(
                    text = "Lưu gần nhất",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                else -> Text(
                    text = if (levelPercent == null) "Chưa có tín hiệu" else "Sẵn sàng",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
            if (isActiveMic) {
                Spacer(modifier = Modifier.height(3.dp))
                BadgeRow(icon = Icons.Rounded.Mic, label = "Mic chính", color = MaterialTheme.colorScheme.secondary)
            }
        }
    }
}

@Composable
private fun BadgeRow(icon: ImageVector, label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(imageVector = icon, contentDescription = null, tint = color, modifier = Modifier.size(14.dp))
        Spacer(modifier = Modifier.width(3.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = color
        )
    }
}

@Composable
private fun FilterAndSensitivityCard(
    modelFilter: ModelFilterMode,
    minRssi: Int,
    onFilterChange: (ModelFilterMode) -> Unit,
    onMinRssiChange: (Int) -> Unit
) {
    FeatureCard(
        icon = Icons.Rounded.Tune,
        title = "Bộ lọc tín hiệu BLE",
        subtitle = "Giảm nhiễu từ AirPods của người bên cạnh bằng cách lọc model và ngưỡng cường độ tín hiệu."
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = modelFilter == ModelFilterMode.ALL_AIRPODS,
                onClick = { onFilterChange(ModelFilterMode.ALL_AIRPODS) },
                label = { Text("Tất cả AirPods") }
            )
            FilterChip(
                selected = modelFilter == ModelFilterMode.AIRPODS_PRO_1_ONLY,
                onClick = { onFilterChange(ModelFilterMode.AIRPODS_PRO_1_ONLY) },
                label = { Text("Chỉ Pro Gen 1 (0x0E20)") }
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("Ngưỡng khoảng cách (RSSI)", style = MaterialTheme.typography.bodyMedium)
            Text(
                text = "$minRssi dBm",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Slider(
            value = minRssi.toFloat(),
            onValueChange = { onMinRssiChange(it.roundToInt()) },
            valueRange = -95f..-45f,
            steps = 9
        )
    }
}

@Composable
private fun AncControlCard(
    currentMode: AapAncMode?,
    onSelectMode: (AapAncMode) -> Unit
) {
    val modes = listOf(AapAncMode.OFF, AapAncMode.ANC, AapAncMode.TRANSPARENCY)
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "Kiểm soát tiếng ồn (AAP trực tiếp)",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                modes.forEach { mode ->
                    val selected = currentMode == mode
                    if (selected) {
                        Button(
                            onClick = { onSelectMode(mode) },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
                        ) {
                            Text(mode.label, maxLines = 1)
                        }
                    } else {
                        OutlinedButton(
                            onClick = { onSelectMode(mode) },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
                        ) {
                            Text(mode.label, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FindMyGuidanceCard(
    rssi: Int?,
    useOpenPodsBatching: Boolean,
    isXiaomiBluetoothAddonEnabled: Boolean,
    onToggleOpenPodsBatching: () -> Unit,
    onOpenXiaomiBluetoothSettings: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer
        ),
        shape = RoundedCornerShape(20.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Đã thấy AirPods Pro đang phát Find My (0x12)" +
                        (rssi?.let { " • $it dBm" } ?: ""),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Hiện chỉ nhận được gói Find My (0x12), chưa thấy gói pin (0x07). Hãy thử:\n" +
                    "1. Đặt ít nhất 1 tai nghe vào hộp sạc → đóng nắp 2 giây → mở nắp sát điện thoại (hoặc bấm giữ nút sau hộp 1 giây).\n" +
                    "2. Bật chế độ quét OpenPods (HyperOS) bên dưới để chống HyperOS nuốt gói BLE.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )
            Spacer(modifier = Modifier.height(10.dp))
            Button(
                onClick = onToggleOpenPodsBatching,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    if (useOpenPodsBatching) "Đang bật chế độ OpenPods (nhấn để tắt)"
                    else "Thử chế độ quét OpenPods (HyperOS)"
                )
            }
            if (isXiaomiBluetoothAddonEnabled) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Phát hiện tiện ích hệ thống com.xiaomi.bluetooth đang bật — theo CAPod #538, tạm TẮT tiện ích này rồi ghép nối lại AirPods có thể mở khóa cả AAP 1% + ANC trên HyperOS không cần root.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.9f)
                )
                Spacer(modifier = Modifier.height(6.dp))
                OutlinedButton(
                    onClick = onOpenXiaomiBluetoothSettings,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Mở com.xiaomi.bluetooth")
                }
            }
        }
    }
}

@Composable
private fun DiagnosticsCard(
    uiState: AirPodsUiState,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onClearCache: () -> Unit,
    onReconnectAap: () -> Unit,
    onStrict07FilterToggle: (Boolean) -> Unit,
    onOpenPodsBatchingToggle: (Boolean) -> Unit,
    onAutoTryAapToggle: (Boolean) -> Unit
) {
    val status = uiState.activeStatus
    val clipboard = LocalClipboardManager.current
    var copiedNotice by remember { mutableStateOf(false) }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
        )
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleExpanded)
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Chẩn đoán AAP L2CAP & BLE",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (expanded) "Thu gọn" else "Mở rộng"
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
                    HorizontalDivider()
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Kết nối trực tiếp AAP L2CAP (0x1001):",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    DiagnosticLine(
                        "Trạng thái AAP",
                        when (uiState.aapConnectionState) {
                            AapConnectionState.CONNECTED -> "Đã kết nối"
                            AapConnectionState.CONNECTING -> "Đang kết nối…"
                            AapConnectionState.DISCONNECTED -> "Chưa kết nối"
                        }
                    )
                    uiState.aapStrategy?.let { DiagnosticLine("Socket hiện tại", it) }
                    DiagnosticLine("Gói AAP nhận được", "${uiState.aapPacketsReceived}")
                    uiState.aapLastError?.let { err ->
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Lỗi AAP: $err",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    uiState.aapAttemptSummary?.let { summary ->
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Kết quả thử các kiểu socket:",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = summary,
                                modifier = Modifier.padding(8.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                    uiState.aapLastRawHex?.let { hex ->
                        Spacer(modifier = Modifier.height(4.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = hex.chunked(2).joinToString(" "),
                                modifier = Modifier.padding(8.dp),
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Tự thử L2CAP AAP khi mở app (tắt để giảm độ trễ HyperOS)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = uiState.features.autoTryAapL2cap,
                            onCheckedChange = onAutoTryAapToggle
                        )
                    }
                    OutlinedButton(onClick = onReconnectAap) {
                        Text("Thử kết nối lại AAP (0x1001)")
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    HorizontalDivider()
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Quét BLE Apple (0x004C):",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    DiagnosticLine(
                        "Pin HFP (getBatteryLevel)",
                        uiState.hfpFallbackBattery?.let { "$it%" } ?: "Không hỗ trợ (-1)"
                    )
                    DiagnosticLine("Tổng gói BLE nhận được", "${uiState.totalBlePacketsSeen}")
                    DiagnosticLine("Gói Apple 0x004C", "${uiState.appleBlePacketsSeen}")
                    DiagnosticLine("Gói 0x07 Proximity", "${uiState.proximity07PacketsSeen}")
                    uiState.bleCadenceMs?.let { cadence ->
                        DiagnosticLine("Chu kỳ gói BLE AirPods", "$cadence ms")
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Bộ lọc cứng 0x07 0x19 (OpenPods)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = uiState.useStrict07BleFilter,
                            onCheckedChange = onStrict07FilterToggle
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Chế độ gom gói OpenPods (reportDelay=1ms + flush)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = uiState.useOpenPodsBatching,
                            onCheckedChange = onOpenPodsBatchingToggle
                        )
                    }
                    DiagnosticLine(
                        "Tiện ích com.xiaomi.bluetooth",
                        if (uiState.isXiaomiBluetoothAddonEnabled) "Đang bật" else "Đã tắt / Không có"
                    )
                    uiState.bleWorkerError?.let { err ->
                        Text(
                            text = "Lỗi BLE worker: $err",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    DiagnosticLine("Quyền Vị trí chính xác", if (uiState.hasLocationPermission) "Đã cấp" else "Chưa cấp")
                    DiagnosticLine("Công tắc Vị trí (GPS)", if (uiState.isLocationEnabled) "Đang bật" else "Đang tắt")
                    uiState.lastAppleRssi?.let { rssi ->
                        DiagnosticLine("RSSI gói Apple mạnh nhất", "$rssi dBm")
                    }

                    if (uiState.topAppleBleSamples.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Top 3 gói Apple 0x004C gần đây:",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        uiState.topAppleBleSamples.forEach { sample ->
                            Surface(
                                color = MaterialTheme.colorScheme.surface,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 3.dp)
                            ) {
                                Column(modifier = Modifier.padding(8.dp)) {
                                    Text(
                                        text = "Type ${sample.typeHex} • ${sample.length}B • ${sample.rssi} dBm" +
                                            if (sample.isProximity07) " [0x07!]" else "",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (sample.isProximity07) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = sample.hex.chunked(2).joinToString(" "),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }
                            }
                        }
                    }

                    if (status != null) {
                        Spacer(modifier = Modifier.height(6.dp))
                        DiagnosticLine("Nguồn pin đang hiển thị", status.batterySource.badgeLabel)
                        val timeText = remember(status.timestampMs) {
                            SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(status.timestampMs))
                        }
                        DiagnosticLine("Cập nhật lúc", timeText)
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            val report = buildString {
                                appendLine("=== AirPods Companion Diagnostics (v1.3.1) ===")
                                appendLine("Device: ${uiState.selectedOrConnectedAirPods?.name} (${uiState.selectedOrConnectedAirPods?.address})")
                                appendLine("ClassicConnected=${uiState.isClassicConnected}, HFP=${uiState.isHfpCallProfileConnected}, HfpBatt=${uiState.hfpFallbackBattery}, XiaomiAddon=${uiState.isXiaomiBluetoothAddonEnabled}")
                                appendLine("AAP State=${uiState.aapConnectionState}, Strategy=${uiState.aapStrategy}, Packets=${uiState.aapPacketsReceived}")
                                appendLine("AAP Error=${uiState.aapLastError}")
                                appendLine("AAP Summary:\n${uiState.aapAttemptSummary}")
                                appendLine("AAP LastHex=${uiState.aapLastRawHex}")
                                appendLine("BLE Total=${uiState.totalBlePacketsSeen}, Apple0x004C=${uiState.appleBlePacketsSeen}, Prox0x07=${uiState.proximity07PacketsSeen}, CadenceMs=${uiState.bleCadenceMs}, OpenPodsBatch=${uiState.useOpenPodsBatching}, WorkerErr=${uiState.bleWorkerError}")
                                appendLine("LocPerm=${uiState.hasLocationPermission}, LocEnabled=${uiState.isLocationEnabled}")
                                uiState.topAppleBleSamples.forEachIndexed { idx, s ->
                                    appendLine("Sample#${idx + 1}: type=${s.typeHex} len=${s.length} rssi=${s.rssi} hex=${s.hex}")
                                }
                            }
                            clipboard.setText(AnnotatedString(report))
                            copiedNotice = true
                        }) {
                            Text(if (copiedNotice) "Đã sao chép!" else "Sao chép nhật ký")
                        }
                        TextButton(onClick = {
                            copiedNotice = false
                            onClearCache()
                        }) {
                            Text("Xóa bộ đếm")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagnosticLine(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(text = label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun UsageTipCard() {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
        )
    ) {
        Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.Top) {
            Icon(
                imageVector = Icons.Rounded.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = "Mẹo: Bạn có thể thêm Widget \"AirPods Battery\" ra màn hình chính hoặc thêm ô \"AirPods\" vào Cài đặt nhanh (Quick Settings). AirPods Pro Gen 1 (0x0E20) phát pin hộp sạc khi mở nắp hộp gần điện thoại 2–3 giây. Chế độ Chống ồn (ANC) / Xuyên âm vẫn chuyển trực tiếp bằng thao tác bóp giữ thân tai nghe.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun PairedDevicePickerDialog(
    devices: List<PairedBluetoothDevice>,
    selectedAddress: String?,
    onSelect: (String?) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Chọn AirPods đã ghép nối") },
        text = {
            if (devices.isEmpty()) {
                Text("Không tìm thấy thiết bị Bluetooth đã ghép nối. Hãy ghép nối AirPods trong Cài đặt Bluetooth trước.")
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onSelect(null) }
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Tự động nhận diện AirPods",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            if (selectedAddress == null) {
                                Icon(Icons.Rounded.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                    items(devices, key = { it.address }) { device ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onSelect(device.address) }
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = device.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (device.isLikelyAirPods) FontWeight.SemiBold else FontWeight.Normal
                                )
                                Text(
                                    text = buildString {
                                        append(device.address)
                                        if (device.isConnected) append(" • Đang kết nối")
                                        if (device.isLikelyAirPods) append(" • Apple/AirPods")
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (selectedAddress == device.address) {
                                Icon(Icons.Rounded.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Đóng") }
        }
    )
}
