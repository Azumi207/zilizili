package com.replayradio.android

import android.app.PictureInPictureParams
import android.content.pm.ActivityInfo
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import coil.compose.AsyncImage
import com.replayradio.android.ui.AppTab
import com.replayradio.android.ui.MainViewModel
import com.replayradio.android.ui.screens.LiveRoomScreen
import com.replayradio.android.ui.screens.MonitorScreen
import com.replayradio.android.ui.screens.OnboardingScreen
import com.replayradio.android.ui.screens.PlaylistScreen
import com.replayradio.android.ui.screens.QrLoginDialog
import com.replayradio.android.ui.screens.RadioScreen
import com.replayradio.android.ui.screens.ScheduleScreen
import com.replayradio.android.ui.screens.SettingsScreen
import com.replayradio.android.ui.theme.ReplayRadioTheme

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()
    private val isFullscreenState = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            val state by viewModel.uiState.collectAsState()
            val player by viewModel.playerFlow.collectAsState()
            val isFullscreen by isFullscreenState
            val context = LocalContext.current

            LaunchedEffect(state.toastMessage) {
                state.toastMessage?.let { msg ->
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    viewModel.consumeToast()
                }
            }

            BackHandler(enabled = isFullscreen) {
                setFullscreen(false)
            }

            ReplayRadioTheme(
                darkTheme = state.settings.darkTheme,
                accentHex = state.activeStation?.accentHex ?: "#FF3B4E"
            ) {
                when {
                    !state.initialized -> {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                    state.stations.isEmpty() || state.showAddStationDialog -> {
                        OnboardingScreen(
                            probeLoading = state.probeLoading,
                            probeResult = state.probeResult,
                            probeError = state.probeError,
                            isLoggedIn = state.credentials.isLoggedIn,
                            loggedUname = state.credentials.uname,
                            canCancel = state.stations.isNotEmpty(),
                            onProbe = viewModel::probeStreamer,
                            onConfirmSave = viewModel::saveProbedStation,
                            onOpenQrLogin = viewModel::openQrLogin,
                            onCancel = { viewModel.setShowAddStationDialog(false) }
                        )
                    }
                    else -> {
                        MainScaffold(
                            viewModel = viewModel,
                            player = player,
                            isFullscreen = isFullscreen,
                            onToggleFullscreen = { setFullscreen(!isFullscreen) },
                            onEnterPip = { enterPip() }
                        )
                    }
                }

                if (state.showQrDialog) {
                    QrLoginDialog(
                        qrUrl = state.qrData?.url,
                        statusText = state.qrStatusText,
                        onRefresh = viewModel::openQrLogin,
                        onDismiss = viewModel::closeQrLogin
                    )
                }
            }
        }
    }

    private fun setFullscreen(enable: Boolean) {
        isFullscreenState.value = enable
        requestedOrientation = if (enable) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (enable) {
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun enterPip() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(Rational(16, 9))
                .build()
            enterPictureInPictureMode(params)
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (viewModel.uiState.value.isPlaying) {
            enterPip()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainScaffold(
    viewModel: MainViewModel,
    player: androidx.media3.common.Player?,
    isFullscreen: Boolean,
    onToggleFullscreen: () -> Unit,
    onEnterPip: () -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    var showStationMenu by remember { mutableStateOf(false) }
    var showQualityDialog by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            if (!isFullscreen) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    ),
                    title = {
                        Box {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.clickable { showStationMenu = true }
                            ) {
                                AsyncImage(
                                    model = state.activeStation?.face,
                                    contentDescription = state.activeStation?.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(30.dp)
                                        .clip(CircleShape)
                                )
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = state.activeStation?.name ?: "噼里啪啦",
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "点击切换主播频道 ▾",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            DropdownMenu(
                                expanded = showStationMenu,
                                onDismissRequest = { showStationMenu = false }
                            ) {
                                state.stations.forEach { st ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = st.name + if (st.id == state.activeStationId) " ✓" else "",
                                                fontWeight = if (st.id == state.activeStationId) FontWeight.Bold else FontWeight.Normal
                                            )
                                        },
                                        onClick = {
                                            showStationMenu = false
                                            viewModel.switchStation(st.id)
                                        }
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("+ 添加新主播", color = MaterialTheme.colorScheme.primary) },
                                    onClick = {
                                        showStationMenu = false
                                        viewModel.setShowAddStationDialog(true)
                                    }
                                )
                            }
                        }
                    }
                )
            }
        },
        bottomBar = {
            if (!isFullscreen) {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                    val tabs = listOf(
                        AppTab.RADIO to Icons.Default.Radio,
                        AppTab.LIVE to Icons.Default.LiveTv,
                        AppTab.SCHEDULE to Icons.Default.CalendarMonth,
                        AppTab.PLAYLIST to Icons.AutoMirrored.Filled.QueueMusic,
                        AppTab.MONITOR to Icons.Default.GridView,
                        AppTab.SETTINGS to Icons.Default.Settings
                    )
                    tabs.forEach { (tab, icon) ->
                        NavigationBarItem(
                            selected = state.selectedTab == tab,
                            onClick = { viewModel.selectTab(tab) },
                            icon = { Icon(icon, contentDescription = tab.label) },
                            label = { Text(tab.label, fontSize = 10.sp) }
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(if (isFullscreen) androidx.compose.foundation.layout.PaddingValues(0.dp) else innerPadding)
        ) {
            when (state.selectedTab) {
                AppTab.RADIO -> RadioScreen(
                    state = state,
                    player = player,
                    isFullscreen = isFullscreen,
                    onTogglePlayPause = viewModel::togglePlayPause,
                    onToggleMute = viewModel::toggleMute,
                    onQualityClick = { showQualityDialog = true },
                    onToggleFullscreen = onToggleFullscreen,
                    onEnterPip = onEnterPip,
                    onResetLiveClock = viewModel::resetToLiveClock,
                    onJumpProgram = { idx -> viewModel.jumpToProgram(idx) },
                    onRefreshPrograms = viewModel::refreshPrograms,
                    onGoLiveRoom = { viewModel.selectTab(AppTab.LIVE) }
                )
                AppTab.LIVE -> LiveRoomScreen(
                    state = state,
                    player = player,
                    isFullscreen = isFullscreen,
                    onTogglePlayPause = viewModel::togglePlayPause,
                    onToggleMute = viewModel::toggleMute,
                    onQualityClick = { showQualityDialog = true },
                    onToggleFullscreen = onToggleFullscreen,
                    onEnterPip = onEnterPip,
                    onRefreshLive = {
                        val roomId = state.liveRoomOverrideId ?: state.activeStation?.roomId.orEmpty()
                        viewModel.enterLiveRoom(state.activeStation?.mid.orEmpty(), roomId)
                    },
                    onSendDanmu = viewModel::sendDanmu
                )
                AppTab.SCHEDULE -> ScheduleScreen(
                    state = state,
                    onSelectHorizon = viewModel::setScheduleHorizon,
                    onJumpProgram = { idx -> viewModel.jumpToProgram(idx) }
                )
                AppTab.PLAYLIST -> PlaylistScreen(
                    state = state,
                    player = player,
                    isFullscreen = isFullscreen,
                    onImportPlaylist = viewModel::importPlaylist,
                    onDeletePlaylist = viewModel::deletePlaylist,
                    onPlayTrack = viewModel::playPlaylistTrack,
                    onTogglePlayPause = viewModel::togglePlayPause,
                    onToggleMute = viewModel::toggleMute,
                    onQualityClick = { showQualityDialog = true },
                    onToggleFullscreen = onToggleFullscreen,
                    onEnterPip = onEnterPip
                )
                AppTab.MONITOR -> MonitorScreen(
                    state = state,
                    onRefresh = viewModel::refreshMonitorWall,
                    onToggleColumns = viewModel::toggleMonitorColumns,
                    onOpenLiveRoom = viewModel::openRoomInLiveTab
                )
                AppTab.SETTINGS -> SettingsScreen(
                    state = state,
                    onOpenQrLogin = viewModel::openQrLogin,
                    onLogout = viewModel::logoutBilibili,
                    onAddStation = { viewModel.setShowAddStationDialog(true) },
                    onSwitchStation = viewModel::switchStation,
                    onDeleteStation = viewModel::deleteStation,
                    onUpdateAccent = viewModel::updateStationAccent,
                    onToggleDarkTheme = viewModel::toggleDarkTheme,
                    onToggleDefaultMuted = viewModel::toggleDefaultMuted,
                    onSelectPreferredQn = viewModel::setPreferredQuality
                )
            }
        }
    }

    if (showQualityDialog && state.availableQualities.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { showQualityDialog = false },
            title = { Text("切换画质") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    state.availableQualities.forEach { opt ->
                        TextButton(
                            onClick = {
                                showQualityDialog = false
                                viewModel.switchQuality(opt.qn)
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(opt.desc)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showQualityDialog = false }) {
                    Text("取消")
                }
            }
        )
    }
}
