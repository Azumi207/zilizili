package com.replayradio.android.player

import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.replayradio.android.ReplayRadioApp
import com.replayradio.android.data.network.BiliClient
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * 原生 Media3 前台播放服务：
 * - 锁屏/后台持续播放并自动展示系统媒体通知栏控制
 * - 通过 OkHttp Interceptor 为每一条 B 站媒体流请求自动附加 Referer / UA / Cookie，
 *   无需本机 Python 代理即可原生播放 1080P 回放流与 HLS/FLV 直播流
 */
class RadioPlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        val app = application as ReplayRadioApp

        val mainReferer = HttpUrl.Builder().scheme("https").host(BiliClient.HOST_WWW).build().toString()
        val liveReferer = HttpUrl.Builder().scheme("https").host(BiliClient.HOST_LIVE).build().toString()

        val headerInterceptor = Interceptor { chain ->
            val original = chain.request()
            val host = original.url.host
            val referer = if (host.contains("live") || original.url.encodedPath.contains("live-bvc")) {
                liveReferer
            } else {
                mainReferer
            }
            val cred = runBlocking { app.prefs.getCredentials() }
            val reqBuilder = original.newBuilder()
                .header("User-Agent", BiliClient.USER_AGENT)
                .header("Referer", referer)
            if (cred.sessdata.isNotBlank()) {
                reqBuilder.header("Cookie", "SESSDATA=${cred.sessdata}")
            }
            chain.proceed(reqBuilder.build())
        }

        val mediaOkHttp = OkHttpClient.Builder()
            .addInterceptor(headerInterceptor)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()

        val dataSourceFactory = OkHttpDataSource.Factory(mediaOkHttp)
        val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory)

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(mediaSourceFactory)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()

        mediaSession = MediaSession.Builder(this, player).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        mediaSession?.run {
            player.release()
            release()
            mediaSession = null
        }
        super.onDestroy()
    }
}
