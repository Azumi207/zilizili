package com.replayradio.android.ui

import android.app.Application
import android.content.ComponentName
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.replayradio.android.ReplayRadioApp
import com.replayradio.android.data.model.AppSettings
import com.replayradio.android.data.model.BiliCredentials
import com.replayradio.android.data.model.DanmuMessage
import com.replayradio.android.data.model.DanmuType
import com.replayradio.android.data.model.FollowingLiveItem
import com.replayradio.android.data.model.LiveRoomStatus
import com.replayradio.android.data.model.Playlist
import com.replayradio.android.data.model.PlaylistItem
import com.replayradio.android.data.model.ProbeResult
import com.replayradio.android.data.model.QrCodeData
import com.replayradio.android.data.model.QualityOption
import com.replayradio.android.data.model.ReplayProgram
import com.replayradio.android.data.model.Station
import com.replayradio.android.data.network.BiliDanmuClient
import com.replayradio.android.domain.RadioClock
import com.replayradio.android.player.RadioPlaybackService
import com.replayradio.android.ui.theme.AccentPalette
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.UUID

enum class AppTab(val label: String) {
    RADIO("电台"),
    LIVE("直播间"),
    SCHEDULE("节目单"),
    PLAYLIST("歌单"),
    MONITOR("监控室"),
    SETTINGS("设置")
}

enum class PlayMode {
    RADIO_24H,
    LIVE_ROOM,
    PLAYLIST_TRACK
}

data class MainUiState(
    val initialized: Boolean = false,
    val selectedTab: AppTab = AppTab.RADIO,
    val stations: List<Station> = emptyList(),
    val activeStationId: String = "",
    val settings: AppSettings = AppSettings(),
    val credentials: BiliCredentials = BiliCredentials(),

    // 首屏/添加主播探测
    val showAddStationDialog: Boolean = false,
    val probeLoading: Boolean = false,
    val probeResult: ProbeResult? = null,
    val probeError: String? = null,

    // 24 小时回放电台状态
    val programs: List<ReplayProgram> = emptyList(),
    val programsLoading: Boolean = false,
    val programsError: String? = null,
    val driftSec: Long = 0L,
    val currentSlot: RadioClock.CurrentSlot? = null,

    // 播放器状态
    val playMode: PlayMode = PlayMode.RADIO_24H,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val isMuted: Boolean = false,
    val playerPositionMs: Long = 0L,
    val playerDurationMs: Long = 0L,
    val currentQualityLabel: String = "",
    val availableQualities: List<QualityOption> = emptyList(),
    val playerError: String? = null,

    // 直播间 & 实时弹幕
    val liveStatus: LiveRoomStatus? = null,
    val liveLoading: Boolean = false,
    val liveRoomOverrideId: String? = null,
    val danmuList: List<DanmuMessage> = emptyList(),
    val livePopularity: Int = 0,
    val danmuSending: Boolean = false,

    // 节目单
    val scheduleHorizonHours: Int = 24,

    // 歌单
    val playlists: List<Playlist> = emptyList(),
    val playlistImporting: Boolean = false,
    val activePlaylistId: String? = null,
    val activeTrackIndex: Int = -1,

    // 监控室
    val monitorItems: List<FollowingLiveItem> = emptyList(),
    val monitorLoading: Boolean = false,
    val monitorColumns: Int = 2,

    // 扫码登录弹窗
    val showQrDialog: Boolean = false,
    val qrData: QrCodeData? = null,
    val qrStatusText: String = "",

    // 全局提示
    val toastMessage: String? = null
) {
    val activeStation: Station?
        get() = stations.firstOrNull { it.id == activeStationId } ?: stations.firstOrNull()

    val isDrifted: Boolean
        get() = driftSec != 0L
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as ReplayRadioApp
    private val prefs = app.prefs
    private val bili = app.biliClient
    private val danmuClient = BiliDanmuClient(bili, prefs)

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private val _playerFlow = MutableStateFlow<Player?>(null)
    val playerFlow: StateFlow<Player?> = _playerFlow.asStateFlow()

    private var mediaController: MediaController? = null
    private var loadedProgramBvid: String = ""
    private var clockJob: Job? = null
    private var qrPollJob: Job? = null
    private var lastLoadedStationId: String = ""

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _uiState.update { it.copy(isPlaying = isPlaying) }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            val buffering = playbackState == Player.STATE_BUFFERING
            _uiState.update { it.copy(isBuffering = buffering) }
            if (playbackState == Player.STATE_ENDED) {
                handleTrackEnded()
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            _uiState.update {
                it.copy(
                    isBuffering = false,
                    playerError = "播放失败：${error.localizedMessage ?: error.errorCodeName}"
                )
            }
        }
    }

    init {
        connectMediaController()
        observePreferences()
        observeDanmu()
        startRadioClockLoop()
    }

    private fun connectMediaController() {
        viewModelScope.launch {
            runCatching {
                val token = SessionToken(app, ComponentName(app, RadioPlaybackService::class.java))
                val controller = MediaController.Builder(app, token).buildAsync().await()
                mediaController = controller
                controller.addListener(playerListener)
                val muted = _uiState.value.settings.defaultMuted
                controller.volume = if (muted) 0f else 1f
                _uiState.update { it.copy(isMuted = muted) }
                _playerFlow.value = controller
            }
        }
    }

    private fun observePreferences() {
        viewModelScope.launch {
            combine(
                prefs.stationsFlow,
                prefs.activeStationIdFlow,
                prefs.settingsFlow,
                prefs.credentialsFlow,
                prefs.playlistsFlow
            ) { stations, activeId, settings, creds, playlists ->
                val resolvedId = activeId?.takeIf { id -> stations.any { it.id == id } }
                    ?: stations.firstOrNull { it.isMain }?.id
                    ?: stations.firstOrNull()?.id
                    ?: ""
                _uiState.update { cur ->
                    cur.copy(
                        initialized = true,
                        stations = stations,
                        activeStationId = resolvedId,
                        settings = settings,
                        credentials = creds,
                        playlists = playlists
                    )
                }
                resolvedId
            }.collect { stationId ->
                if (stationId.isNotBlank() && stationId != lastLoadedStationId) {
                    lastLoadedStationId = stationId
                    val station = _uiState.value.stations.firstOrNull { it.id == stationId }
                    if (station != null) {
                        loadStationData(station, forceRefresh = false)
                    }
                }
            }
        }
    }

    private fun observeDanmu() {
        viewModelScope.launch {
            danmuClient.messages.collect { msg ->
                if (msg.type == DanmuType.POPULARITY) {
                    _uiState.update { it.copy(livePopularity = msg.price) }
                } else {
                    _uiState.update { state ->
                        val updated = (state.danmuList + msg).takeLast(150)
                        state.copy(danmuList = updated)
                    }
                }
            }
        }
    }

    private fun startRadioClockLoop() {
        clockJob?.cancel()
        clockJob = viewModelScope.launch {
            while (isActive) {
                val state = _uiState.value
                val ctrl = mediaController
                val posMs = ctrl?.currentPosition?.coerceAtLeast(0L) ?: 0L
                val durMs = ctrl?.duration?.coerceAtLeast(0L) ?: 0L

                if (state.programs.isNotEmpty()) {
                    val slot = RadioClock.currentSlot(state.programs, state.driftSec)
                    _uiState.update {
                        it.copy(
                            currentSlot = slot,
                            playerPositionMs = posMs,
                            playerDurationMs = durMs
                        )
                    }
                    if (state.playMode == PlayMode.RADIO_24H && slot != null && slot.program.bvid != loadedProgramBvid) {
                        playRadioSlot(slot)
                    }
                } else {
                    _uiState.update {
                        it.copy(playerPositionMs = posMs, playerDurationMs = durMs)
                    }
                }
                delay(1000L)
            }
        }
    }

    // ---- 频道与回放加载 ----

    fun selectTab(tab: AppTab) {
        _uiState.update { it.copy(selectedTab = tab) }
        val station = _uiState.value.activeStation
        when (tab) {
            AppTab.RADIO -> {
                danmuClient.disconnect()
                _uiState.update { it.copy(playMode = PlayMode.RADIO_24H, liveRoomOverrideId = null) }
                val slot = _uiState.value.currentSlot
                if (slot != null && slot.program.bvid != loadedProgramBvid) {
                    playRadioSlot(slot)
                }
            }
            AppTab.LIVE -> {
                val roomId = _uiState.value.liveRoomOverrideId ?: station?.roomId.orEmpty()
                if (roomId.isNotBlank()) {
                    enterLiveRoom(mid = station?.mid.orEmpty(), roomId = roomId)
                }
            }
            AppTab.MONITOR -> {
                refreshMonitorWall()
            }
            else -> Unit
        }
    }

    fun switchStation(stationId: String) {
        viewModelScope.launch {
            loadedProgramBvid = ""
            _uiState.update { it.copy(driftSec = 0L, liveRoomOverrideId = null) }
            prefs.setActiveStationId(stationId)
        }
    }

    fun refreshPrograms() {
        val station = _uiState.value.activeStation ?: return
        loadStationData(station, forceRefresh = true)
    }

    private fun loadStationData(station: Station, forceRefresh: Boolean) {
        viewModelScope.launch {
            _uiState.update { it.copy(programsLoading = true, programsError = null) }
            if (!forceRefresh) {
                val cached = prefs.getCachedPrograms(station.id)
                if (cached.isNotEmpty()) {
                    val slot = RadioClock.currentSlot(cached, 0L)
                    _uiState.update {
                        it.copy(programs = cached, currentSlot = slot, programsLoading = false)
                    }
                    if (_uiState.value.playMode == PlayMode.RADIO_24H && slot != null) {
                        playRadioSlot(slot)
                    }
                }
            }

            runCatching {
                val fetched = bili.fetchPrograms(station.mid, station.seriesId, station.seriesKind)
                if (fetched.isNotEmpty()) {
                    prefs.saveCachedPrograms(station.id, fetched)
                    val slot = RadioClock.currentSlot(fetched, _uiState.value.driftSec)
                    _uiState.update {
                        it.copy(
                            programs = fetched,
                            currentSlot = slot,
                            programsLoading = false,
                            programsError = null
                        )
                    }
                    if (_uiState.value.playMode == PlayMode.RADIO_24H && slot != null) {
                        playRadioSlot(slot)
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            programsLoading = false,
                            programsError = if (it.programs.isEmpty()) "该回放合集暂无可播视频" else null
                        )
                    }
                }
            }.onFailure { e ->
                _uiState.update {
                    it.copy(
                        programsLoading = false,
                        programsError = if (it.programs.isEmpty()) "拉取回放清单失败：${e.message}" else null
                    )
                }
            }

            // 后台顺便刷新一次开播状态
            if (station.roomId.isNotBlank()) {
                runCatching {
                    val live = bili.fetchLiveRoomStatus(station.mid, station.roomId)
                    _uiState.update { it.copy(liveStatus = live) }
                }
            }
        }
    }

    private fun playRadioSlot(slot: RadioClock.CurrentSlot, qnOverride: Int? = null) {
        loadedProgramBvid = slot.program.bvid
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    playMode = PlayMode.RADIO_24H,
                    isBuffering = true,
                    playerError = null
                )
            }
            val qn = qnOverride ?: _uiState.value.settings.preferredQn
            runCatching {
                val playRes = bili.fetchVodPlayUrl(slot.program.bvid, slot.program.cid, qn)
                val stationName = _uiState.value.activeStation?.name ?: "噼里啪啦"
                startMediaPlayback(
                    url = playRes.mediaUrl,
                    title = slot.program.title,
                    artist = "$stationName · 24H 回放电台",
                    artworkUrl = slot.program.pic,
                    startPositionMs = slot.offsetSec * 1000L
                )
                _uiState.update {
                    it.copy(
                        currentQualityLabel = playRes.currentDesc,
                        availableQualities = playRes.acceptQualities,
                        playerError = null
                    )
                }
            }.onFailure { e ->
                _uiState.update {
                    it.copy(isBuffering = false, playerError = "加载回放失败：${e.message}")
                }
            }
        }
    }

    fun jumpToProgram(index: Int, offsetSec: Long = 0L) {
        val programs = _uiState.value.programs
        if (index !in programs.indices) return
        val newDrift = RadioClock.driftForJump(programs, index, offsetSec)
        val slot = RadioClock.currentSlot(programs, newDrift) ?: return
        loadedProgramBvid = ""
        _uiState.update {
            it.copy(
                selectedTab = AppTab.RADIO,
                playMode = PlayMode.RADIO_24H,
                driftSec = newDrift,
                currentSlot = slot
            )
        }
        playRadioSlot(slot)
    }

    fun resetToLiveClock() {
        val programs = _uiState.value.programs
        if (programs.isEmpty()) return
        val slot = RadioClock.currentSlot(programs, 0L) ?: return
        loadedProgramBvid = ""
        _uiState.update {
            it.copy(
                playMode = PlayMode.RADIO_24H,
                driftSec = 0L,
                currentSlot = slot
            )
        }
        playRadioSlot(slot)
        showToast("已对齐到 24 小时频道实时进度")
    }

    fun setScheduleHorizon(hours: Int) {
        _uiState.update { it.copy(scheduleHorizonHours = hours) }
    }

    // ---- 直播间与实时弹幕 ----

    fun openRoomInLiveTab(item: FollowingLiveItem) {
        _uiState.update {
            it.copy(
                selectedTab = AppTab.LIVE,
                liveRoomOverrideId = item.roomId,
                danmuList = emptyList()
            )
        }
        enterLiveRoom(item.uid, item.roomId)
    }

    fun enterLiveRoom(mid: String, roomId: String, qnOverride: Int? = null) {
        if (roomId.isBlank()) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    playMode = PlayMode.LIVE_ROOM,
                    liveLoading = true,
                    playerError = null
                )
            }
            danmuClient.connect(roomId)

            runCatching {
                val status = if (mid.isNotBlank()) {
                    bili.fetchLiveRoomStatus(mid, roomId)
                } else {
                    bili.fetchRoomBasicInfo(roomId)
                }
                _uiState.update { it.copy(liveStatus = status, liveLoading = false) }
                if (status.living) {
                    val stream = bili.fetchLivePlayUrl(status.roomId, qnOverride ?: 10000)
                    startMediaPlayback(
                        url = stream.streamUrl,
                        title = status.title.ifBlank { "${status.uname} 的直播间" },
                        artist = status.uname.ifBlank { "B 站直播" },
                        artworkUrl = status.cover,
                        startPositionMs = 0L
                    )
                    val curDesc = stream.qualities.firstOrNull { it.qn == stream.currentQn }?.desc ?: "原画"
                    _uiState.update {
                        it.copy(
                            currentQualityLabel = curDesc,
                            availableQualities = stream.qualities,
                            playerError = null
                        )
                    }
                } else {
                    mediaController?.pause()
                    _uiState.update { it.copy(isBuffering = false, playerError = null) }
                }
            }.onFailure { e ->
                _uiState.update {
                    it.copy(liveLoading = false, isBuffering = false, playerError = "直播间加载失败：${e.message}")
                }
            }
        }
    }

    fun sendDanmu(text: String) {
        val roomId = _uiState.value.liveStatus?.roomId
            ?: _uiState.value.liveRoomOverrideId
            ?: _uiState.value.activeStation?.roomId
            ?: return
        if (text.isBlank()) return
        viewModelScope.launch {
            _uiState.update { it.copy(danmuSending = true) }
            val res = bili.sendLiveDanmu(roomId, text)
            _uiState.update { it.copy(danmuSending = false) }
            res.onSuccess {
                showToast("弹幕已发送")
            }.onFailure { e ->
                showToast(e.message ?: "弹幕发送失败")
            }
        }
    }

    // ---- 歌单导入与连播 ----

    fun importPlaylist(input: String) {
        if (input.isBlank()) return
        viewModelScope.launch {
            _uiState.update { it.copy(playlistImporting = true) }
            runCatching {
                val created = bili.importPlaylistFromInput(input)
                val updated = listOf(created) + _uiState.value.playlists
                prefs.savePlaylists(updated)
                showToast("已导入歌单「${created.name}」(${created.items.size} 首)")
            }.onFailure { e ->
                showToast("导入失败：${e.message}")
            }
            _uiState.update { it.copy(playlistImporting = false) }
        }
    }

    fun deletePlaylist(playlistId: String) {
        viewModelScope.launch {
            val updated = _uiState.value.playlists.filterNot { it.id == playlistId }
            prefs.savePlaylists(updated)
        }
    }

    fun playPlaylistTrack(playlist: Playlist, index: Int) {
        val item = playlist.items.getOrNull(index) ?: return
        danmuClient.disconnect()
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    playMode = PlayMode.PLAYLIST_TRACK,
                    activePlaylistId = playlist.id,
                    activeTrackIndex = index,
                    isBuffering = true,
                    playerError = null
                )
            }
            runCatching {
                val playRes = bili.fetchVodPlayUrl(item.bvid, item.cid, _uiState.value.settings.preferredQn)
                startMediaPlayback(
                    url = playRes.mediaUrl,
                    title = item.title,
                    artist = item.artist.ifBlank { playlist.name },
                    artworkUrl = item.pic,
                    startPositionMs = 0L
                )
                _uiState.update {
                    it.copy(
                        currentQualityLabel = playRes.currentDesc,
                        availableQualities = playRes.acceptQualities
                    )
                }
            }.onFailure { e ->
                _uiState.update { it.copy(isBuffering = false, playerError = "歌单播放失败：${e.message}") }
            }
        }
    }

    // ---- 监控室 ----

    fun refreshMonitorWall() {
        viewModelScope.launch {
            _uiState.update { it.copy(monitorLoading = true) }
            runCatching {
                val items = bili.fetchMonitorLiveList(_uiState.value.stations)
                _uiState.update { it.copy(monitorItems = items, monitorLoading = false) }
            }.onFailure { e ->
                _uiState.update { it.copy(monitorLoading = false) }
                showToast("刷新监控室失败：${e.message}")
            }
        }
    }

    fun toggleMonitorColumns() {
        _uiState.update { it.copy(monitorColumns = if (it.monitorColumns == 2) 1 else 2) }
    }

    // ---- 播放器通用控制 ----

    private fun startMediaPlayback(
        url: String,
        title: String,
        artist: String,
        artworkUrl: String,
        startPositionMs: Long
    ) {
        val ctrl = mediaController ?: return
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .apply {
                if (artworkUrl.isNotBlank()) setArtworkUri(Uri.parse(artworkUrl))
            }
            .build()
        val mediaItem = MediaItem.Builder()
            .setUri(url)
            .setMediaMetadata(metadata)
            .build()
        ctrl.setMediaItem(mediaItem, startPositionMs)
        ctrl.prepare()
        ctrl.play()
    }

    fun togglePlayPause() {
        val ctrl = mediaController ?: return
        if (ctrl.isPlaying) ctrl.pause() else ctrl.play()
    }

    fun toggleMute() {
        val ctrl = mediaController ?: return
        val nextMuted = !_uiState.value.isMuted
        ctrl.volume = if (nextMuted) 0f else 1f
        _uiState.update { it.copy(isMuted = nextMuted) }
    }

    fun switchQuality(qn: Int) {
        val state = _uiState.value
        when (state.playMode) {
            PlayMode.RADIO_24H -> {
                val slot = state.currentSlot ?: return
                playRadioSlot(slot, qnOverride = qn)
            }
            PlayMode.LIVE_ROOM -> {
                val roomId = state.liveStatus?.roomId ?: return
                enterLiveRoom(state.liveStatus.uid, roomId, qnOverride = qn)
            }
            PlayMode.PLAYLIST_TRACK -> {
                val pl = state.playlists.firstOrNull { it.id == state.activePlaylistId } ?: return
                viewModelScope.launch {
                    prefs.updateSettings { it.copy(preferredQn = qn) }
                    playPlaylistTrack(pl, state.activeTrackIndex)
                }
            }
        }
    }

    private fun handleTrackEnded() {
        val state = _uiState.value
        when (state.playMode) {
            PlayMode.RADIO_24H -> {
                val slot = RadioClock.currentSlot(state.programs, state.driftSec)
                if (slot != null) {
                    loadedProgramBvid = ""
                    playRadioSlot(slot)
                }
            }
            PlayMode.PLAYLIST_TRACK -> {
                val pl = state.playlists.firstOrNull { it.id == state.activePlaylistId } ?: return
                val nextIdx = (state.activeTrackIndex + 1) % pl.items.size
                playPlaylistTrack(pl, nextIdx)
            }
            PlayMode.LIVE_ROOM -> Unit
        }
    }

    // ---- 主播管理与首屏引导 ----

    fun setShowAddStationDialog(show: Boolean) {
        _uiState.update {
            it.copy(
                showAddStationDialog = show,
                probeResult = if (show) it.probeResult else null,
                probeError = if (show) it.probeError else null
            )
        }
    }

    fun probeStreamer(rawInput: String) {
        if (rawInput.isBlank()) return
        viewModelScope.launch {
            _uiState.update { it.copy(probeLoading = true, probeError = null, probeResult = null) }
            runCatching {
                bili.probeUid(rawInput)
            }.onSuccess { res ->
                _uiState.update { it.copy(probeLoading = false, probeResult = res) }
            }.onFailure { e ->
                _uiState.update { it.copy(probeLoading = false, probeError = e.message ?: "检测失败") }
            }
        }
    }

    fun saveProbedStation(
        probe: ProbeResult,
        selectedSeriesId: String,
        customName: String,
        accentHex: String
    ) {
        viewModelScope.launch {
            val chosenSource = probe.sources.firstOrNull { it.id == selectedSeriesId }
                ?: probe.sources.firstOrNull()
            val existing = _uiState.value.stations
            val stationId = "st_${probe.mid}"
            val newStation = Station(
                id = stationId,
                mid = probe.mid,
                name = customName.trim().ifBlank { probe.name.ifBlank { "UID ${probe.mid}" } },
                roomId = probe.roomId,
                seriesId = chosenSource?.id.orEmpty(),
                seriesKind = chosenSource?.kind ?: "series",
                seriesName = chosenSource?.name.orEmpty(),
                face = probe.face,
                accentHex = accentHex.ifBlank { AccentPalette.first() },
                isMain = existing.isEmpty()
            )
            val updated = existing.filterNot { it.id == stationId } + newStation
            prefs.saveStations(updated)
            prefs.setActiveStationId(stationId)
            loadedProgramBvid = ""
            lastLoadedStationId = ""
            _uiState.update {
                it.copy(
                    showAddStationDialog = false,
                    probeResult = null,
                    probeError = null,
                    driftSec = 0L,
                    selectedTab = AppTab.RADIO
                )
            }
            showToast("已添加主播「${newStation.name}」")
        }
    }

    fun updateStationAccent(stationId: String, accentHex: String) {
        viewModelScope.launch {
            val updated = _uiState.value.stations.map {
                if (it.id == stationId) it.copy(accentHex = accentHex) else it
            }
            prefs.saveStations(updated)
        }
    }

    fun deleteStation(stationId: String) {
        viewModelScope.launch {
            val updated = _uiState.value.stations.filterNot { it.id == stationId }
            prefs.saveStations(updated)
            if (_uiState.value.activeStationId == stationId) {
                val nextId = updated.firstOrNull()?.id.orEmpty()
                prefs.setActiveStationId(nextId)
                loadedProgramBvid = ""
                lastLoadedStationId = ""
                if (nextId.isBlank()) {
                    mediaController?.stop()
                    _uiState.update { it.copy(programs = emptyList(), currentSlot = null) }
                }
            }
        }
    }

    // ---- 扫码登录与设置 ----

    fun openQrLogin() {
        _uiState.update {
            it.copy(showQrDialog = true, qrData = null, qrStatusText = "正在获取登录二维码…")
        }
        qrPollJob?.cancel()
        qrPollJob = viewModelScope.launch {
            runCatching {
                val qr = bili.generateQrCode()
                _uiState.update {
                    it.copy(qrData = qr, qrStatusText = "请用 B 站手机 App 扫码登录")
                }
                while (isActive) {
                    delay(2000L)
                    val poll = bili.pollQrCode(qr.qrcodeKey)
                    when (poll.code) {
                        0 -> {
                            _uiState.update {
                                it.copy(
                                    qrStatusText = "登录成功！",
                                    showQrDialog = false
                                )
                            }
                            showToast("B 站登录成功，已解锁高画质与发弹幕")
                            break
                        }
                        86090 -> _uiState.update { it.copy(qrStatusText = "已扫码，请在 B 站 App 上点确认") }
                        86038 -> {
                            _uiState.update { it.copy(qrStatusText = "二维码已过期，请点击刷新") }
                            break
                        }
                        else -> _uiState.update { it.copy(qrStatusText = "等待扫码…") }
                    }
                }
            }.onFailure { e ->
                _uiState.update { it.copy(qrStatusText = "获取二维码失败：${e.message}") }
            }
        }
    }

    fun closeQrLogin() {
        qrPollJob?.cancel()
        _uiState.update { it.copy(showQrDialog = false) }
    }

    fun logoutBilibili() {
        viewModelScope.launch {
            prefs.clearCredentials()
            showToast("已退出 B 站登录")
        }
    }

    fun toggleDarkTheme(dark: Boolean) {
        viewModelScope.launch {
            prefs.updateSettings { it.copy(darkTheme = dark) }
        }
    }

    fun toggleDefaultMuted(muted: Boolean) {
        viewModelScope.launch {
            prefs.updateSettings { it.copy(defaultMuted = muted) }
        }
    }

    fun setPreferredQuality(qn: Int) {
        viewModelScope.launch {
            prefs.updateSettings { it.copy(preferredQn = qn) }
        }
    }

    fun showToast(msg: String) {
        _uiState.update { it.copy(toastMessage = msg) }
    }

    fun consumeToast() {
        _uiState.update { it.copy(toastMessage = null) }
    }

    override fun onCleared() {
        super.onCleared()
        clockJob?.cancel()
        qrPollJob?.cancel()
        danmuClient.disconnect()
        mediaController?.removeListener(playerListener)
        mediaController?.release()
        mediaController = null
    }
}
