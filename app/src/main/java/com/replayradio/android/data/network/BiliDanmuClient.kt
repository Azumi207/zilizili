package com.replayradio.android.data.network

import com.replayradio.android.data.local.AppPreferences
import com.replayradio.android.data.model.DanmuMessage
import com.replayradio.android.data.model.DanmuType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import java.util.zip.Inflater

/**
 * 原生 B 站直播实时弹幕 WebSocket 客户端（协议与原仓库 tools/serve.py 一致）：
 * 16 字节大端包头 [总长(4) | 头长16(2) | 协议版本(2) | 操作码(4) | 序号1(4)]
 * - op=7: 鉴权包（protover=2 使用 zlib 压缩，无需额外 Brotli 依赖）
 * - op=2: 30 秒心跳包
 * - op=3: 人气值回包
 * - op=5: 弹幕/SC/礼物/开播下播推送包
 */
class BiliDanmuClient(
    private val biliClient: BiliClient,
    private val prefs: AppPreferences
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true }

    private val _messages = MutableSharedFlow<DanmuMessage>(extraBufferCapacity = 128)
    val messages: SharedFlow<DanmuMessage> = _messages.asSharedFlow()

    private var webSocket: WebSocket? = null
    private var heartbeatJob: Job? = null
    private var connectJob: Job? = null
    private var activeRoomId: String = ""

    fun connect(roomId: String) {
        if (roomId.isBlank()) return
        if (activeRoomId == roomId && webSocket != null) return
        disconnect()
        activeRoomId = roomId

        connectJob = scope.launch {
            try {
                val signedUrl = biliClient.wbiSignedUrl(
                    BiliClient.HOST_LIVE_API,
                    "xlive/web-room/v1/index/getDanmuInfo",
                    mapOf("id" to roomId, "type" to "0")
                )
                val buvid3 = prefs.ensureBuvid3()
                val cred = prefs.getCredentials()
                val cookie = buildString {
                    append("buvid3=$buvid3")
                    if (cred.sessdata.isNotBlank()) append("; SESSDATA=${cred.sessdata}")
                }
                val liveReferer = HttpUrl.Builder()
                    .scheme("https")
                    .host(BiliClient.HOST_LIVE)
                    .addPathSegment(roomId)
                    .build()
                    .toString()
                val liveOrigin = HttpUrl.Builder()
                    .scheme("https")
                    .host(BiliClient.HOST_LIVE)
                    .build()
                    .toString()
                    .trimEnd('/')

                val req = Request.Builder()
                    .url(signedUrl)
                    .header("User-Agent", BiliClient.USER_AGENT)
                    .header("Referer", liveReferer)
                    .header("Cookie", cookie)
                    .get()
                    .build()

                val infoObj = biliClient.httpClient.newCall(req).execute().use { resp ->
                    json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                }
                val data = infoObj["data"]?.jsonObject ?: return@launch
                val token = data["token"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val hostObj = data["host_list"]?.jsonArray?.firstOrNull()?.jsonObject
                val host = hostObj?.get("host")?.jsonPrimitive?.contentOrNull ?: "broadcastlv.chat.bilibili.com"
                val port = hostObj?.get("wss_port")?.jsonPrimitive?.intOrNull ?: 443

                val wsUrl = HttpUrl.Builder()
                    .scheme("https")
                    .host(host)
                    .port(port)
                    .addPathSegment("sub")
                    .build()
                    .toString()
                    .replaceFirst("https://", "wss://")

                val wsReq = Request.Builder()
                    .url(wsUrl)
                    .header("User-Agent", BiliClient.USER_AGENT)
                    .header("Origin", liveOrigin)
                    .header("Cookie", cookie)
                    .build()

                val authJson = """{"uid":${cred.uid},"roomid":${roomId.toLongOrNull() ?: 0},"protover":2,"buvid":"$buvid3","platform":"web","type":2,"key":"$token"}"""

                webSocket = biliClient.httpClient.newWebSocket(wsReq, object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        webSocket.send(packPacket(authJson.toByteArray(Charsets.UTF_8), op = 7, ver = 1).toByteString())
                        startHeartbeat(webSocket)
                        _messages.tryEmit(
                            DanmuMessage(
                                id = UUID.randomUUID().toString(),
                                type = DanmuType.SYSTEM,
                                text = "已连接到直播间 $roomId 弹幕服务器"
                            )
                        )
                    }

                    override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                        parsePackets(bytes.toByteArray())
                    }

                    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                        heartbeatJob?.cancel()
                        _messages.tryEmit(
                            DanmuMessage(
                                id = UUID.randomUUID().toString(),
                                type = DanmuType.SYSTEM,
                                text = "弹幕连接中断：${t.message ?: "网络异常"}"
                            )
                        )
                    }

                    override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                        heartbeatJob?.cancel()
                    }
                })
            } catch (e: Exception) {
                _messages.tryEmit(
                    DanmuMessage(
                        id = UUID.randomUUID().toString(),
                        type = DanmuType.SYSTEM,
                        text = "弹幕连接失败：${e.message ?: "未知错误"}"
                    )
                )
            }
        }
    }

    fun disconnect() {
        connectJob?.cancel()
        heartbeatJob?.cancel()
        webSocket?.close(1000, "bye")
        webSocket = null
        activeRoomId = ""
    }

    private fun startHeartbeat(ws: WebSocket) {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            while (isActive) {
                delay(30_000L)
                ws.send(packPacket("[object Object]".toByteArray(Charsets.UTF_8), op = 2, ver = 1).toByteString())
            }
        }
    }

    private fun packPacket(body: ByteArray, op: Int, ver: Int): ByteArray {
        val buf = ByteBuffer.allocate(16 + body.size).order(ByteOrder.BIG_ENDIAN)
        buf.putInt(16 + body.size)
        buf.putShort(16)
        buf.putShort(ver.toShort())
        buf.putInt(op)
        buf.putInt(1)
        buf.put(body)
        return buf.array()
    }

    private fun parsePackets(data: ByteArray) {
        var offset = 0
        while (offset + 16 <= data.size) {
            val header = ByteBuffer.wrap(data, offset, 16).order(ByteOrder.BIG_ENDIAN)
            val totalLen = header.int
            val headerLen = header.short.toInt()
            val ver = header.short.toInt()
            val op = header.int
            if (totalLen < 16 || offset + totalLen > data.size) return

            val bodyStart = offset + headerLen
            val bodyLen = totalLen - headerLen
            val body = data.copyOfRange(bodyStart, bodyStart + bodyLen)

            when (op) {
                3 -> {
                    if (body.size >= 4) {
                        val pop = ByteBuffer.wrap(body, 0, 4).order(ByteOrder.BIG_ENDIAN).int
                        _messages.tryEmit(
                            DanmuMessage(
                                id = "pop-$pop",
                                type = DanmuType.POPULARITY,
                                price = pop
                            )
                        )
                    }
                }
                5 -> {
                    when (ver) {
                        2 -> {
                            val inflated = inflateZlib(body)
                            if (inflated.isNotEmpty()) parsePackets(inflated)
                        }
                        0 -> handleJsonCommand(body.toString(Charsets.UTF_8))
                    }
                }
            }
            offset += totalLen
        }
    }

    private fun handleJsonCommand(rawJson: String) {
        runCatching {
            val obj = json.parseToJsonElement(rawJson).jsonObject
            val cmd = obj["cmd"]?.jsonPrimitive?.contentOrNull.orEmpty()
            when {
                cmd.startsWith("DANMU_MSG") -> {
                    val info = obj["info"]?.jsonArray ?: return
                    val text = info.getOrNull(1)?.jsonPrimitive?.contentOrNull.orEmpty()
                    val user = info.getOrNull(2)?.jsonArray?.getOrNull(1)?.jsonPrimitive?.contentOrNull.orEmpty()
                    if (text.isNotBlank()) {
                        _messages.tryEmit(
                            DanmuMessage(
                                id = UUID.randomUUID().toString(),
                                type = DanmuType.CHAT,
                                user = user,
                                text = text
                            )
                        )
                    }
                }
                cmd == "SUPER_CHAT_MESSAGE" -> {
                    val d = obj["data"]?.jsonObject ?: return
                    val user = d["user_info"]?.jsonObject?.get("uname")?.jsonPrimitive?.contentOrNull.orEmpty()
                    val text = d["message"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val price = d["price"]?.jsonPrimitive?.intOrNull ?: 0
                    _messages.tryEmit(
                        DanmuMessage(
                            id = UUID.randomUUID().toString(),
                            type = DanmuType.SUPER_CHAT,
                            user = user,
                            text = text,
                            price = price
                        )
                    )
                }
                cmd == "SEND_GIFT" -> {
                    val d = obj["data"]?.jsonObject ?: return
                    val user = d["uname"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val giftName = d["giftName"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val num = d["num"]?.jsonPrimitive?.intOrNull ?: 1
                    _messages.tryEmit(
                        DanmuMessage(
                            id = UUID.randomUUID().toString(),
                            type = DanmuType.GIFT,
                            user = user,
                            text = "投喂了 $giftName ×$num"
                        )
                    )
                }
                cmd == "LIVE" -> {
                    _messages.tryEmit(
                        DanmuMessage(
                            id = UUID.randomUUID().toString(),
                            type = DanmuType.SYSTEM,
                            text = "主播已开播！"
                        )
                    )
                }
                cmd == "PREPARING" -> {
                    _messages.tryEmit(
                        DanmuMessage(
                            id = UUID.randomUUID().toString(),
                            type = DanmuType.SYSTEM,
                            text = "主播已下播"
                        )
                    )
                }
            }
        }
    }

    private fun inflateZlib(input: ByteArray): ByteArray {
        return runCatching {
            val inflater = Inflater()
            inflater.setInput(input)
            val out = ByteArrayOutputStream()
            val buf = ByteArray(4096)
            while (!inflater.finished()) {
                val n = inflater.inflate(buf)
                if (n <= 0) break
                out.write(buf, 0, n)
            }
            inflater.end()
            out.toByteArray()
        }.getOrDefault(ByteArray(0))
    }
}
