package com.replayradio.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import com.replayradio.android.data.model.DanmuType
import com.replayradio.android.ui.MainUiState
import com.replayradio.android.ui.components.VideoPlayerBox

@Composable
fun LiveRoomScreen(
    state: MainUiState,
    player: Player?,
    isFullscreen: Boolean,
    onTogglePlayPause: () -> Unit,
    onToggleMute: () -> Unit,
    onQualityClick: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onEnterPip: () -> Unit,
    onRefreshLive: () -> Unit,
    onSendDanmu: (String) -> Unit
) {
    val live = state.liveStatus
    var danmuInput by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(state.danmuList.size) {
        if (state.danmuList.isNotEmpty()) {
            listState.animateScrollToItem(state.danmuList.lastIndex)
        }
    }

    if (isFullscreen && live?.living == true) {
        VideoPlayerBox(
            player = player,
            isPlaying = state.isPlaying,
            isBuffering = state.isBuffering,
            isMuted = state.isMuted,
            qualityLabel = state.currentQualityLabel,
            badgeText = "LIVE · ${live.title}",
            isLiveBadge = true,
            isFullscreen = true,
            errorText = state.playerError,
            onTogglePlayPause = onTogglePlayPause,
            onToggleMute = onToggleMute,
            onQualityClick = onQualityClick,
            onToggleFullscreen = onToggleFullscreen,
            onEnterPip = onEnterPip
        )
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(14.dp)
    ) {
        // 播放器或未开播等待态
        if (live?.living == true) {
            VideoPlayerBox(
                player = player,
                isPlaying = state.isPlaying,
                isBuffering = state.isBuffering,
                isMuted = state.isMuted,
                qualityLabel = state.currentQualityLabel,
                badgeText = "LIVE 直播中",
                isLiveBadge = true,
                isFullscreen = false,
                errorText = state.playerError,
                onTogglePlayPause = onTogglePlayPause,
                onToggleMute = onToggleMute,
                onQualityClick = onQualityClick,
                onToggleFullscreen = onToggleFullscreen,
                onEnterPip = onEnterPip
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surface),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = if (state.liveLoading) "正在查询直播间状态…" else "主播当前未开播",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "房间号 ${live?.roomId ?: state.activeStation?.roomId.orEmpty()} · 弹幕长连接已待命",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // 房间标题栏
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = live?.title?.ifBlank { "${state.activeStation?.name ?: "主播"} 的直播间" }
                            ?: "${state.activeStation?.name ?: "主播"} 的直播间",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                    Text(
                        text = buildString {
                            append(live?.uname?.ifBlank { state.activeStation?.name.orEmpty() }.orEmpty())
                            if (!live?.areaName.isNullOrBlank()) append(" · ${live?.areaName}")
                            if (state.livePopularity > 0) append(" · 人气 ${state.livePopularity}")
                        },
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onRefreshLive) {
                    Icon(Icons.Default.Refresh, contentDescription = "刷新直播间")
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // 实时弹幕列表
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            if (state.danmuList.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "等待实时弹幕…",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(state.danmuList, key = { it.id }) { msg ->
                        when (msg.type) {
                            DanmuType.SUPER_CHAT -> {
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(8.dp)) {
                                        Text(
                                            text = "SC ¥${msg.price} · ${msg.user}",
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.sp,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        Text(text = msg.text, fontSize = 13.sp)
                                    }
                                }
                            }
                            DanmuType.GIFT -> {
                                Text(
                                    text = "🎁 ${msg.user} ${msg.text}",
                                    fontSize = 12.sp,
                                    color = Color(0xFFF59E0B)
                                )
                            }
                            DanmuType.SYSTEM -> {
                                Text(
                                    text = "• ${msg.text}",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            else -> {
                                Text(
                                    text = buildAnnotatedString {
                                        withStyle(SpanStyle(color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)) {
                                            append("${msg.user}: ")
                                        }
                                        append(msg.text)
                                    },
                                    fontSize = 13.sp,
                                    lineHeight = 18.sp
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        // 发弹幕输入栏
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = danmuInput,
                onValueChange = { danmuInput = it },
                placeholder = {
                    Text(
                        if (state.credentials.isLoggedIn) "发一条弹幕参与互动…" else "在设置页扫码登录后即可发弹幕",
                        fontSize = 13.sp
                    )
                },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            IconButton(
                onClick = {
                    val txt = danmuInput.trim()
                    if (txt.isNotBlank()) {
                        onSendDanmu(txt)
                        danmuInput = ""
                    }
                },
                enabled = !state.danmuSending && danmuInput.isNotBlank()
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Send,
                    contentDescription = "发送弹幕",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp)
                )
            }
        }
    }
}
