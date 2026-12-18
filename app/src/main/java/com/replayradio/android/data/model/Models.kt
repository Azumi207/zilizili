package com.replayradio.android.data.model

import kotlinx.serialization.Serializable

@Serializable
data class Station(
    val id: String,
    val mid: String,
    val name: String,
    val shortName: String = "",
    val roomId: String = "",
    val seriesId: String = "",
    val seriesKind: String = "series", // "series" or "season"
    val seriesName: String = "",
    val face: String = "",
    val accentHex: String = "#FF3B4E",
    val isMain: Boolean = false
)

@Serializable
data class SeriesCandidate(
    val id: String,
    val name: String,
    val total: Int,
    val kind: String // "series" or "season"
)

data class ProbeResult(
    val mid: String,
    val viaRoom: String = "",
    val name: String,
    val roomId: String,
    val face: String,
    val living: Boolean,
    val sources: List<SeriesCandidate>,
    val suggestedId: String,
    val error: String = ""
)

@Serializable
data class ReplayProgram(
    val bvid: String,
    val aid: Long = 0L,
    val cid: Long = 0L,
    val title: String,
    val pic: String = "",
    val durationSec: Long,
    val pubdate: Long = 0L,
    val partIndex: Int = 1,
    val partTitle: String = "",
    val totalParts: Int = 1
)

data class QualityOption(
    val qn: Int,
    val desc: String
)

data class PlayUrlResult(
    val mediaUrl: String,
    val currentQn: Int,
    val currentDesc: String,
    val acceptQualities: List<QualityOption>,
    val isLogged: Boolean
)

data class LiveRoomStatus(
    val roomId: String,
    val uid: String,
    val uname: String,
    val title: String,
    val cover: String,
    val face: String,
    val living: Boolean,
    val online: Int = 0,
    val areaName: String = ""
)

data class LiveStreamResult(
    val streamUrl: String,
    val format: String, // "hls" or "flv"
    val currentQn: Int,
    val qualities: List<QualityOption>
)

enum class DanmuType {
    CHAT,
    SUPER_CHAT,
    GIFT,
    SYSTEM,
    POPULARITY
}

data class DanmuMessage(
    val id: String,
    val type: DanmuType,
    val user: String = "",
    val text: String = "",
    val price: Int = 0,
    val timestampMs: Long = System.currentTimeMillis()
)

@Serializable
data class PlaylistItem(
    val bvid: String,
    val cid: Long = 0L,
    val title: String,
    val artist: String = "",
    val pic: String = "",
    val durationSec: Long = 0L
)

@Serializable
data class Playlist(
    val id: String,
    val name: String,
    val items: List<PlaylistItem> = emptyList()
)

data class FollowingLiveItem(
    val uid: String,
    val roomId: String,
    val uname: String,
    val title: String,
    val cover: String,
    val face: String,
    val living: Boolean,
    val online: Int = 0,
    val isStation: Boolean = false
)

@Serializable
data class BiliCredentials(
    val sessdata: String = "",
    val biliJct: String = "",
    val buvid3: String = "",
    val uid: Long = 0L,
    val uname: String = "",
    val face: String = ""
) {
    val isLoggedIn: Boolean get() = sessdata.isNotBlank()
}

data class QrCodeData(
    val url: String,
    val qrcodeKey: String
)

data class QrPollResult(
    val code: Int, // 86101 waiting, 86090 scanned, 86038 expired, 0 success
    val message: String,
    val loggedIn: Boolean = false
)

@Serializable
data class AppSettings(
    val darkTheme: Boolean = true,
    val defaultMuted: Boolean = false,
    val preferredQn: Int = 80 // 80=1080P, 64=720P, 32=480P, 16=360P
)
