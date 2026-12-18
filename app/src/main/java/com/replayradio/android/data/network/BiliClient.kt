package com.replayradio.android.data.network

import com.replayradio.android.data.local.AppPreferences
import com.replayradio.android.data.model.BiliCredentials
import com.replayradio.android.data.model.FollowingLiveItem
import com.replayradio.android.data.model.LiveRoomStatus
import com.replayradio.android.data.model.LiveStreamResult
import com.replayradio.android.data.model.PlayUrlResult
import com.replayradio.android.data.model.Playlist
import com.replayradio.android.data.model.PlaylistItem
import com.replayradio.android.data.model.ProbeResult
import com.replayradio.android.data.model.QrCodeData
import com.replayradio.android.data.model.QrPollResult
import com.replayradio.android.data.model.QualityOption
import com.replayradio.android.data.model.ReplayProgram
import com.replayradio.android.data.model.SeriesCandidate
import com.replayradio.android.data.model.Station
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit

class BiliClient(private val prefs: AppPreferences) {

    companion object {
        private const val BASE_DOMAIN = "bilibili.com"
        const val HOST_API = "api.$BASE_DOMAIN"
        const val HOST_LIVE_API = "api.live.$BASE_DOMAIN"
        const val HOST_PASSPORT = "passport.$BASE_DOMAIN"
        const val HOST_WWW = "www.$BASE_DOMAIN"
        const val HOST_LIVE = "live.$BASE_DOMAIN"
        const val HOST_SPACE = "space.$BASE_DOMAIN"

        const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

        private val WBI_MIXIN = intArrayOf(
            46, 47, 18, 2, 53, 8, 23, 32, 15, 50, 10, 31, 58, 3, 45, 35,
            27, 43, 5, 49, 33, 9, 42, 19, 29, 28, 14, 39, 12, 38, 41, 13,
            37, 48, 7, 16, 24, 55, 40, 61, 26, 17, 0, 1, 60, 51, 30, 4,
            22, 25, 54, 21, 56, 59, 6, 63, 57, 62, 11, 36, 20, 34, 44, 52
        )

        val QN_DESC = mapOf(
            120 to "4K",
            116 to "1080P60",
            112 to "1080P+",
            80 to "1080P",
            64 to "720P",
            32 to "480P",
            16 to "360P"
        )
    }

    val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val json = Json { ignoreUnknownKeys = true }

    @Volatile
    private var cachedWbiKey: String? = null

    @Volatile
    private var cachedWbiAt: Long = 0L

    private fun buildUrl(
        host: String,
        path: String,
        params: List<Pair<String, String>> = emptyList()
    ): HttpUrl {
        val builder = HttpUrl.Builder()
            .scheme("https")
            .host(host)
            .addPathSegments(path.trimStart('/'))
        for ((k, v) in params) {
            builder.addQueryParameter(k, v)
        }
        return builder.build()
    }

    private fun refererUrl(host: String, path: String = ""): String {
        val b = HttpUrl.Builder().scheme("https").host(host)
        if (path.isNotBlank()) b.addPathSegments(path.trimStart('/'))
        return b.build().toString()
    }

    private suspend fun buildCookieHeader(anon: Boolean = false): String {
        val buvid3 = prefs.ensureBuvid3()
        if (anon) return "buvid3=$buvid3"
        val cred = prefs.getCredentials()
        val parts = mutableListOf("buvid3=$buvid3")
        if (cred.sessdata.isNotBlank()) parts.add("SESSDATA=${cred.sessdata}")
        if (cred.biliJct.isNotBlank()) parts.add("bili_jct=${cred.biliJct}")
        return parts.joinToString("; ")
    }

    private suspend fun biliGetJson(
        url: HttpUrl,
        referer: String = refererUrl(HOST_WWW),
        anon: Boolean = false
    ): JsonObject = withContext(Dispatchers.IO) {
        val originHost = if (referer.contains(HOST_LIVE)) HOST_LIVE else HOST_WWW
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Referer", referer)
            .header("Origin", refererUrl(originHost).trimEnd('/'))
            .header("Accept", "application/json, text/plain, */*")
            .header("Cookie", buildCookieHeader(anon))
            .get()
            .build()
        httpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw RuntimeException("HTTP ${resp.code}: ${body.take(120)}")
            }
            json.parseToJsonElement(body).jsonObject
        }
    }

    private suspend fun wbiKey(): String {
        val now = System.currentTimeMillis()
        val cur = cachedWbiKey
        if (!cur.isNullOrBlank() && now - cachedWbiAt < 3600_000L) return cur
        return runCatching {
            val nav = biliGetJson(buildUrl(HOST_API, "x/web-interface/nav"))
            val wbiImg = nav["data"]?.obj?.get("wbi_img")?.obj
            val imgUrl = wbiImg?.get("img_url")?.str.orEmpty()
            val subUrl = wbiImg?.get("sub_url")?.str.orEmpty()
            val imgKey = imgUrl.substringAfterLast('/').substringBefore('.')
            val subKey = subUrl.substringAfterLast('/').substringBefore('.')
            val raw = imgKey + subKey
            val mixed = buildString {
                for (idx in WBI_MIXIN) {
                    if (idx < raw.length) append(raw[idx])
                }
            }.take(32)
            if (mixed.isNotBlank()) {
                cachedWbiKey = mixed
                cachedWbiAt = now
            }
            mixed
        }.getOrDefault("")
    }

    suspend fun wbiSignedUrl(host: String, path: String, params: Map<String, String>): HttpUrl {
        val key = wbiKey()
        val all = params.toMutableMap()
        all["wts"] = (System.currentTimeMillis() / 1000L).toString()
        val sorted = all.entries.sortedBy { it.key }
        val encodedQuery = sorted.joinToString("&") { (k, v) ->
            "${encodeUrl(k)}=${encodeUrl(v)}"
        }
        val builder = HttpUrl.Builder()
            .scheme("https")
            .host(host)
            .addPathSegments(path.trimStart('/'))
        for ((k, v) in sorted) {
            builder.addQueryParameter(k, v)
        }
        if (key.isNotBlank()) {
            builder.addQueryParameter("w_rid", md5Hex(encodedQuery + key))
        }
        return builder.build()
    }

    // ---- 主播探测与合集/系列发现 ----

    suspend fun probeUid(rawInput: String): ProbeResult {
        val raw = rawInput.trim()
        var viaRoom = ""
        val liveMatch = Regex("${Regex.escape(HOST_LIVE)}/(\\d+)").find(raw)
        val spaceMatch = Regex("${Regex.escape(HOST_SPACE)}/(\\d+)").find(raw)

        val mid = when {
            liveMatch != null -> {
                val roomId = liveMatch.groupValues[1]
                val info = fetchRoomBasicInfo(roomId)
                viaRoom = info.roomId
                info.uid.ifBlank { throw RuntimeException("该直播间未绑定主播 UID") }
            }
            spaceMatch != null -> spaceMatch.groupValues[1]
            raw.all { it.isDigit() } && raw.isNotEmpty() -> {
                var candidateMid = raw
                runCatching {
                    val roomInfo = fetchRoomBasicInfo(raw)
                    if (roomInfo.uid.isNotBlank() && roomInfo.uid != raw && roomInfo.living) {
                        candidateMid = roomInfo.uid
                        viaRoom = raw
                    }
                }
                candidateMid
            }
            else -> throw RuntimeException("请输入纯数字 B 站 UID，或粘贴主播空间 / 直播间链接")
        }

        val liveData = biliGetJson(
            buildUrl(HOST_LIVE_API, "room/v1/Room/get_status_info_by_uids", listOf("uids[]" to mid)),
            referer = refererUrl(HOST_LIVE)
        )
        if (liveData["code"]?.int != 0) {
            throw RuntimeException("查询主播失败：${liveData["message"]?.str}")
        }
        val info = liveData["data"]?.obj?.get(mid)?.obj
            ?: throw RuntimeException("未找到 UID $mid，请确认是 B 站空间号")

        var sources = emptyList<SeriesCandidate>()
        var suggested = ""
        var err = ""
        try {
            val discovered = discoverSeries(mid)
            sources = discovered.first
            suggested = discovered.second
        } catch (e: Exception) {
            err = e.message ?: "未找到回放合集或系列"
        }

        return ProbeResult(
            mid = mid,
            viaRoom = viaRoom,
            name = info["uname"]?.str.orEmpty().trim(),
            roomId = info["room_id"]?.str.orEmpty(),
            face = normalizeHttps(info["face"]?.str.orEmpty()),
            living = (info["live_status"]?.int ?: 0) == 1,
            sources = sources,
            suggestedId = suggested,
            error = err
        )
    }

    suspend fun discoverSeries(mid: String): Pair<List<SeriesCandidate>, String> {
        val url = buildUrl(
            HOST_API,
            "x/polymer/web-space/seasons_series_list",
            listOf("mid" to mid, "page_size" to "20", "page_num" to "1", "web_location" to "333.1387")
        )
        val d = biliGetJson(url, referer = refererUrl(HOST_SPACE, "$mid/lists"))
        if (d["code"]?.int != 0) {
            throw RuntimeException("系列列表接口错误：${d["message"]?.str}")
        }
        val lists = d["data"]?.obj?.get("items_lists")?.obj
        val candidates = mutableListOf<SeriesCandidate>()
        listOf("series" to "series_list", "season" to "seasons_list").forEach { (kind, key) ->
            lists?.get(key)?.arr?.forEach { elem ->
                val it = elem.obj ?: return@forEach
                val meta = it["meta"]?.obj ?: it
                val sid = meta["series_id"]?.str ?: meta["season_id"]?.str ?: it["id"]?.str
                if (!sid.isNullOrBlank()) {
                    candidates.add(
                        SeriesCandidate(
                            id = sid,
                            name = meta["name"]?.str ?: it["name"]?.str ?: "未命名",
                            total = meta["total"]?.int ?: it["total"]?.int ?: 0,
                            kind = kind
                        )
                    )
                }
            }
        }
        if (candidates.isEmpty()) {
            throw RuntimeException("这位主播的「合集和系列」里还没有内容")
        }
        val replay = candidates.filter { it.name.contains("回放") || it.name.contains("录播") }
        val picked = (replay.ifEmpty { candidates }).maxByOrNull { it.total } ?: candidates.first()
        return candidates to picked.id
    }

    // ---- 回放节目单拉取 ----

    suspend fun fetchPrograms(
        mid: String,
        seriesId: String,
        seriesKind: String,
        maxPages: Int = 6
    ): List<ReplayProgram> {
        if (mid.isBlank() || seriesId.isBlank()) return emptyList()
        val result = mutableListOf<ReplayProgram>()
        val pageSize = 30

        for (page in 1..maxPages) {
            val d = if (seriesKind == "season") {
                biliGetJson(
                    buildUrl(
                        HOST_API,
                        "x/polymer/web-space/seasons_archives_list",
                        listOf(
                            "mid" to mid,
                            "season_id" to seriesId,
                            "sort_reverse" to "false",
                            "page_num" to page.toString(),
                            "page_size" to pageSize.toString()
                        )
                    ),
                    referer = refererUrl(HOST_SPACE, "$mid/lists")
                )
            } else {
                biliGetJson(
                    buildUrl(
                        HOST_API,
                        "x/series/archives",
                        listOf(
                            "mid" to mid,
                            "series_id" to seriesId,
                            "only_normal" to "true",
                            "sort" to "desc",
                            "pn" to page.toString(),
                            "ps" to pageSize.toString()
                        )
                    ),
                    referer = refererUrl(HOST_SPACE, "$mid/lists/$seriesId")
                )
            }
            if (d["code"]?.int != 0) break
            val archives = d["data"]?.obj?.get("archives")?.arr ?: break
            if (archives.isEmpty()) break

            for (item in archives) {
                val obj = item.obj ?: continue
                val bvid = obj["bvid"]?.str.orEmpty()
                if (bvid.isBlank()) continue
                val dur = obj["duration"]?.long ?: 0L
                if (dur <= 0L) continue
                result.add(
                    ReplayProgram(
                        bvid = bvid,
                        aid = obj["aid"]?.long ?: 0L,
                        cid = 0L,
                        title = obj["title"]?.str.orEmpty(),
                        pic = normalizeHttps(obj["pic"]?.str.orEmpty()),
                        durationSec = dur,
                        pubdate = obj["pubdate"]?.long ?: 0L
                    )
                )
            }
            if (archives.size < pageSize) break
        }
        return result
    }

    suspend fun resolveCid(bvid: String): Long {
        val d = biliGetJson(
            buildUrl(HOST_API, "x/player/pagelist", listOf("bvid" to bvid)),
            referer = refererUrl(HOST_WWW, "video/$bvid")
        )
        val first = d["data"]?.arr?.firstOrNull()?.obj
        return first?.get("cid")?.long ?: throw RuntimeException("无法获取视频 CID ($bvid)")
    }

    suspend fun fetchVodPlayUrl(bvid: String, cid: Long, qn: Int = 80): PlayUrlResult {
        val resolvedCid = if (cid > 0L) cid else resolveCid(bvid)
        val url = buildUrl(
            HOST_API,
            "x/player/playurl",
            listOf(
                "bvid" to bvid,
                "cid" to resolvedCid.toString(),
                "qn" to qn.toString(),
                "fnval" to "1",
                "fnver" to "0",
                "fourk" to "0",
                "platform" to "pc",
                "high_quality" to "1"
            )
        )
        val referer = refererUrl(HOST_WWW, "video/$bvid")
        val d = try {
            biliGetJson(url, referer = referer, anon = false)
        } catch (_: Exception) {
            biliGetJson(url, referer = referer, anon = true)
        }
        if (d["code"]?.int != 0) {
            throw RuntimeException("取播放地址失败：${d["message"]?.str}")
        }
        val data = d["data"]?.obj ?: throw RuntimeException("播放数据为空")
        val durl = data["durl"]?.arr?.firstOrNull()?.obj
        val mediaUrl = durl?.get("url")?.str.orEmpty()
        if (mediaUrl.isBlank()) throw RuntimeException("未返回可用视频流")

        val curQn = data["quality"]?.int ?: qn
        val accept = data["accept_quality"]?.arr?.mapNotNull { it.int }?.map { q ->
            QualityOption(q, QN_DESC[q] ?: "${q}P")
        }.orEmpty()

        return PlayUrlResult(
            mediaUrl = mediaUrl,
            currentQn = curQn,
            currentDesc = QN_DESC[curQn] ?: "${curQn}P",
            acceptQualities = accept,
            isLogged = prefs.getCredentials().isLoggedIn
        )
    }

    // ---- 直播间状态、取流与发弹幕 ----

    suspend fun fetchRoomBasicInfo(roomId: String): LiveRoomStatus {
        val d = biliGetJson(
            buildUrl(HOST_LIVE_API, "room/v1/Room/get_info", listOf("room_id" to roomId)),
            referer = refererUrl(HOST_LIVE, roomId)
        )
        if (d["code"]?.int != 0) {
            throw RuntimeException("房间信息获取失败：${d["message"]?.str}")
        }
        val data = d["data"]?.obj ?: throw RuntimeException("房间不存在")
        return LiveRoomStatus(
            roomId = data["room_id"]?.str ?: roomId,
            uid = data["uid"]?.str.orEmpty(),
            uname = "",
            title = data["title"]?.str.orEmpty(),
            cover = normalizeHttps((data["user_cover"]?.str ?: data["keyframe"]?.str).orEmpty()),
            face = "",
            living = (data["live_status"]?.int ?: 0) == 1,
            online = data["online"]?.int ?: 0,
            areaName = data["area_name"]?.str.orEmpty()
        )
    }

    suspend fun fetchLiveRoomStatus(mid: String, roomId: String): LiveRoomStatus {
        return try {
            val d = biliGetJson(
                buildUrl(HOST_LIVE_API, "room/v1/Room/get_status_info_by_uids", listOf("uids[]" to mid)),
                referer = refererUrl(HOST_LIVE)
            )
            val info = d["data"]?.obj?.get(mid)?.obj ?: return fetchRoomBasicInfo(roomId)
            LiveRoomStatus(
                roomId = info["room_id"]?.str ?: roomId,
                uid = mid,
                uname = info["uname"]?.str.orEmpty(),
                title = info["title"]?.str.orEmpty(),
                cover = normalizeHttps((info["cover_from_user"]?.str ?: info["keyframe"]?.str).orEmpty()),
                face = normalizeHttps(info["face"]?.str.orEmpty()),
                living = (info["live_status"]?.int ?: 0) == 1,
                online = info["online"]?.int ?: 0,
                areaName = info["area_v2_name"]?.str.orEmpty()
            )
        } catch (_: Exception) {
            fetchRoomBasicInfo(roomId)
        }
    }

    suspend fun fetchLivePlayUrl(roomId: String, qn: Int = 10000): LiveStreamResult {
        val hlsAttempt = runCatching {
            val url = buildUrl(
                HOST_LIVE_API,
                "xlive/web-room/v2/index/getRoomPlayInfo",
                listOf(
                    "room_id" to roomId,
                    "no_playurl" to "0",
                    "mask" to "1",
                    "qn" to qn.toString(),
                    "platform" to "web",
                    "protocol" to "0,1",
                    "format" to "0,1,2",
                    "codec" to "0,1",
                    "dolby" to "5",
                    "panorama" to "1"
                )
            )
            val d = biliGetJson(url, referer = refererUrl(HOST_LIVE, roomId))
            if (d["code"]?.int != 0) error("v2 code=${d["code"]?.int}")
            val playInfo = d["data"]?.obj?.get("playurl_info")?.obj?.get("playurl")?.obj
                ?: error("no playurl_info")
            val qDescs = playInfo["g_qn_desc"]?.arr?.mapNotNull { q ->
                val o = q.obj ?: return@mapNotNull null
                val qv = o["qn"]?.int ?: return@mapNotNull null
                QualityOption(qv, o["desc"]?.str ?: "$qv")
            }.orEmpty()
            val streams = playInfo["stream"]?.arr.orEmpty()
            var chosenUrl = ""
            var chosenFormat = "hls"
            var currentQn = qn
            val orderedStreams = streams.sortedByDescending { it.obj?.get("protocol_name")?.str == "http_hls" }
            outer@ for (st in orderedStreams) {
                val proto = st.obj?.get("protocol_name")?.str.orEmpty()
                val formats = st.obj?.get("format")?.arr.orEmpty()
                for (fmt in formats) {
                    val codecs = fmt.obj?.get("codec")?.arr.orEmpty()
                    for (codec in codecs) {
                        val cObj = codec.obj ?: continue
                        val baseUrl = cObj["base_url"]?.str.orEmpty()
                        val urlInfo = cObj["url_info"]?.arr?.firstOrNull()?.obj ?: continue
                        val host = urlInfo["host"]?.str.orEmpty()
                        val extra = urlInfo["extra"]?.str.orEmpty()
                        if (host.isNotBlank() && baseUrl.isNotBlank()) {
                            chosenUrl = "$host$baseUrl$extra"
                            chosenFormat = if (proto == "http_hls") "hls" else "flv"
                            currentQn = cObj["current_qn"]?.int ?: qn
                            break@outer
                        }
                    }
                }
            }
            if (chosenUrl.isBlank()) error("empty v2 stream url")
            LiveStreamResult(chosenUrl, chosenFormat, currentQn, qDescs)
        }
        if (hlsAttempt.isSuccess) return hlsAttempt.getOrThrow()

        val url = buildUrl(
            HOST_LIVE_API,
            "room/v1/Room/playUrl",
            listOf("cid" to roomId, "qn" to qn.toString(), "platform" to "web", "ptype" to "8")
        )
        val d = biliGetJson(url, referer = refererUrl(HOST_LIVE, roomId))
        if (d["code"]?.int != 0) {
            throw RuntimeException("获取直播流失败：${d["message"]?.str}")
        }
        val data = d["data"]?.obj ?: throw RuntimeException("直播流为空（可能已下播）")
        val flvUrl = data["durl"]?.arr?.firstOrNull()?.obj?.get("url")?.str.orEmpty()
        if (flvUrl.isBlank()) throw RuntimeException("当前未取到直播流地址")
        val qDescs = data["quality_description"]?.arr?.mapNotNull { q ->
            val o = q.obj ?: return@mapNotNull null
            val qv = o["qn"]?.int ?: return@mapNotNull null
            QualityOption(qv, o["desc"]?.str ?: "$qv")
        }.orEmpty()
        return LiveStreamResult(flvUrl, "flv", data["current_qn"]?.int ?: qn, qDescs)
    }

    suspend fun sendLiveDanmu(roomId: String, message: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val cred = prefs.getCredentials()
            if (cred.sessdata.isBlank() || cred.biliJct.isBlank()) {
                error("请先在设置页扫码登录 B 站后再发弹幕")
            }
            val form = FormBody.Builder()
                .add("bubble", "0")
                .add("msg", message.trim())
                .add("color", "16777215")
                .add("mode", "1")
                .add("fontsize", "25")
                .add("rnd", (System.currentTimeMillis() / 1000L).toString())
                .add("roomid", roomId)
                .add("csrf", cred.biliJct)
                .add("csrf_token", cred.biliJct)
                .build()
            val req = Request.Builder()
                .url(buildUrl(HOST_LIVE_API, "msg/send"))
                .header("User-Agent", USER_AGENT)
                .header("Referer", refererUrl(HOST_LIVE, roomId))
                .header("Origin", refererUrl(HOST_LIVE).trimEnd('/'))
                .header("Cookie", buildCookieHeader(false))
                .post(form)
                .build()
            httpClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                val obj = json.parseToJsonElement(body).jsonObject
                if (obj["code"]?.int != 0) {
                    error(obj["message"]?.str ?: obj["msg"]?.str ?: "发送失败")
                }
            }
        }
    }

    // ---- B 站扫码登录 ----

    suspend fun generateQrCode(): QrCodeData {
        val d = biliGetJson(
            buildUrl(HOST_PASSPORT, "x/passport-login/web/qrcode/generate"),
            anon = true
        )
        if (d["code"]?.int != 0) {
            throw RuntimeException("申请二维码失败：${d["message"]?.str}")
        }
        val dd = d["data"]?.obj ?: throw RuntimeException("二维码数据为空")
        return QrCodeData(
            url = dd["url"]?.str.orEmpty(),
            qrcodeKey = dd["qrcode_key"]?.str.orEmpty()
        )
    }

    suspend fun pollQrCode(qrcodeKey: String): QrPollResult = withContext(Dispatchers.IO) {
        val url = buildUrl(
            HOST_PASSPORT,
            "x/passport-login/web/qrcode/poll",
            listOf("qrcode_key" to qrcodeKey, "source" to "main-fe-header")
        )
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Referer", refererUrl(HOST_WWW))
            .get()
            .build()
        httpClient.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            val cookies = resp.headers("Set-Cookie")
            val obj = json.parseToJsonElement(raw).jsonObject
            val dd = obj["data"]?.obj
            val code = dd?.get("code")?.int ?: -1
            val message = dd?.get("message")?.str.orEmpty()
            if (code == 0) {
                var sess = ""
                var jct = ""
                for (c in cookies) {
                    Regex("SESSDATA=([^;]+)").find(c)?.let { sess = it.groupValues[1] }
                    Regex("bili_jct=([^;]+)").find(c)?.let { jct = it.groupValues[1] }
                }
                if (sess.isNotBlank()) {
                    prefs.saveCredentials(sessdata = sess, biliJct = jct)
                    cachedWbiKey = null
                    runCatching { fetchNavUser() }
                }
                QrPollResult(code = 0, message = "登录成功", loggedIn = sess.isNotBlank())
            } else {
                QrPollResult(code = code, message = message, loggedIn = false)
            }
        }
    }

    suspend fun fetchNavUser(): BiliCredentials {
        val cur = prefs.getCredentials()
        if (!cur.isLoggedIn) return cur
        val d = biliGetJson(buildUrl(HOST_API, "x/web-interface/nav"))
        val data = d["data"]?.obj ?: return cur
        val uid = data["mid"]?.long ?: 0L
        val uname = data["uname"]?.str.orEmpty()
        val face = normalizeHttps(data["face"]?.str.orEmpty())
        if (uid > 0L) {
            prefs.saveCredentials(cur.sessdata, cur.biliJct, uid, uname, face)
        }
        return prefs.getCredentials()
    }

    // ---- 监控室：已添加主播 + 关注直播列表 ----

    suspend fun fetchMonitorLiveList(stations: List<Station>): List<FollowingLiveItem> {
        val uidSet = linkedSetOf<String>()
        val stationUids = stations.map { it.mid }.toSet()
        stations.forEach { if (it.mid.isNotBlank()) uidSet.add(it.mid) }

        val cred = prefs.getCredentials()
        if (cred.isLoggedIn && cred.uid > 0L) {
            runCatching {
                val url = wbiSignedUrl(
                    HOST_API,
                    "x/relation/followings",
                    mapOf("vmid" to cred.uid.toString(), "pn" to "1", "ps" to "50")
                )
                val d = biliGetJson(url, referer = refererUrl(HOST_SPACE, "${cred.uid}/fans/follow"))
                d["data"]?.obj?.get("list")?.arr?.forEach { elem ->
                    elem.obj?.get("mid")?.str?.let { uidSet.add(it) }
                }
            }
        }

        if (uidSet.isEmpty()) return emptyList()
        val params = uidSet.take(60).map { "uids[]" to it }
        val d = biliGetJson(
            buildUrl(HOST_LIVE_API, "room/v1/Room/get_status_info_by_uids", params),
            referer = refererUrl(HOST_LIVE)
        )
        val map = d["data"]?.obj ?: return emptyList()
        return map.entries.mapNotNull { (uid, elem) ->
            val info = elem.obj ?: return@mapNotNull null
            FollowingLiveItem(
                uid = uid,
                roomId = info["room_id"]?.str.orEmpty(),
                uname = info["uname"]?.str.orEmpty(),
                title = info["title"]?.str.orEmpty(),
                cover = normalizeHttps((info["cover_from_user"]?.str ?: info["keyframe"]?.str).orEmpty()),
                face = normalizeHttps(info["face"]?.str.orEmpty()),
                living = (info["live_status"]?.int ?: 0) == 1,
                online = info["online"]?.int ?: 0,
                isStation = uid in stationUids
            )
        }.sortedWith(
            compareByDescending<FollowingLiveItem> { it.living }
                .thenByDescending { it.isStation }
                .thenByDescending { it.online }
        )
    }

    // ---- 歌单导入（支持 BV 链接或直接 BV 号） ----

    suspend fun importPlaylistFromInput(input: String): Playlist {
        val bvMatch = Regex("""(BV[0-9A-Za-z]{10})""").find(input.trim())
            ?: throw RuntimeException("未识别到 BV 号，请粘贴包含 BVxxxxxxxxxx 的 B 站视频链接")
        val bvid = bvMatch.groupValues[1]
        val d = biliGetJson(
            buildUrl(HOST_API, "x/web-interface/view", listOf("bvid" to bvid)),
            referer = refererUrl(HOST_WWW, "video/$bvid")
        )
        if (d["code"]?.int != 0) {
            throw RuntimeException("获取视频信息失败：${d["message"]?.str}")
        }
        val data = d["data"]?.obj ?: throw RuntimeException("视频数据为空")
        val title = data["title"]?.str.orEmpty()
        val owner = data["owner"]?.obj?.get("name")?.str.orEmpty()
        val pic = normalizeHttps(data["pic"]?.str.orEmpty())

        val season = data["ugc_season"]?.obj
        if (season != null) {
            val seasonTitle = season["title"]?.str.orEmpty().ifBlank { title }
            val items = mutableListOf<PlaylistItem>()
            season["sections"]?.arr?.forEach { sec ->
                sec.obj?.get("episodes")?.arr?.forEach { ep ->
                    val eo = ep.obj ?: return@forEach
                    val arc = eo["arc"]?.obj
                    val epBvid = eo["bvid"]?.str.orEmpty()
                    if (epBvid.isNotBlank()) {
                        items.add(
                            PlaylistItem(
                                bvid = epBvid,
                                cid = eo["cid"]?.long ?: 0L,
                                title = eo["title"]?.str ?: arc?.get("title")?.str ?: epBvid,
                                artist = owner,
                                pic = normalizeHttps(arc?.get("pic")?.str ?: pic),
                                durationSec = arc?.get("duration")?.long ?: 0L
                            )
                        )
                    }
                }
            }
            if (items.isNotEmpty()) {
                return Playlist(id = UUID.randomUUID().toString(), name = seasonTitle, items = items)
            }
        }

        val pages = data["pages"]?.arr.orEmpty()
        val items = if (pages.size > 1) {
            pages.mapNotNull { p ->
                val po = p.obj ?: return@mapNotNull null
                PlaylistItem(
                    bvid = bvid,
                    cid = po["cid"]?.long ?: 0L,
                    title = po["part"]?.str.orEmpty().ifBlank { title },
                    artist = owner,
                    pic = pic,
                    durationSec = po["duration"]?.long ?: 0L
                )
            }
        } else {
            listOf(
                PlaylistItem(
                    bvid = bvid,
                    cid = data["cid"]?.long ?: 0L,
                    title = title,
                    artist = owner,
                    pic = pic,
                    durationSec = data["duration"]?.long ?: 0L
                )
            )
        }
        return Playlist(id = UUID.randomUUID().toString(), name = title, items = items)
    }

    private fun normalizeHttps(url: String): String {
        return if (url.startsWith("http://")) "https://" + url.removePrefix("http://") else url
    }

    private val JsonElement.obj: JsonObject? get() = runCatching { this.jsonObject }.getOrNull()
    private val JsonElement.arr: JsonArray? get() = runCatching { this.jsonArray }.getOrNull()
    private val JsonElement.str: String? get() = runCatching { this.jsonPrimitive.contentOrNull }.getOrNull()
    private val JsonElement.int: Int? get() = runCatching { this.jsonPrimitive.intOrNull }.getOrNull()
    private val JsonElement.long: Long? get() = runCatching { this.jsonPrimitive.longOrNull }.getOrNull()

    private fun encodeUrl(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    private fun md5Hex(input: String): String {
        val digest = MessageDigest.getInstance("MD5").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
