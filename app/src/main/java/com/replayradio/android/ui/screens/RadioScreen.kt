package com.replayradio.android.ui.screens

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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import coil.compose.AsyncImage
import com.replayradio.android.domain.RadioClock
import com.replayradio.android.ui.MainUiState
import com.replayradio.android.ui.components.VideoPlayerBox

@Composable
fun RadioScreen(
    state: MainUiState,
    player: Player?,
    isFullscreen: Boolean,
    onTogglePlayPause: () -> Unit,
    onToggleMute: () -> Unit,
    onQualityClick: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onEnterPip: () -> Unit,
    onResetLiveClock: () -> Unit,
    onJumpProgram: (Int) -> Unit,
    onRefreshPrograms: () -> Unit,
    onGoLiveRoom: () -> Unit
) {
    val slot = state.currentSlot

    if (isFullscreen) {
        VideoPlayerBox(
            player = player,
            isPlaying = state.isPlaying,
            isBuffering = state.isBuffering,
            isMuted = state.isMuted,
            qualityLabel = state.currentQualityLabel,
            badgeText = if (state.isDrifted) "已偏离频道时钟" else "24H 回放直播中",
            isLiveBadge = !state.isDrifted,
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

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 主播正在直播横幅提示
        if (state.liveStatus?.living == true) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onGoLiveRoom)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.LiveTv,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${state.activeStation?.name ?: "主播"} 正在直播！",
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = state.liveStatus.title.ifBlank { "点击立即进入实时直播间" },
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Text(
                            text = "去直播间 →",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }

        // 播放器区域
        item {
            VideoPlayerBox(
                player = player,
                isPlaying = state.isPlaying,
                isBuffering = state.isBuffering,
                isMuted = state.isMuted,
                qualityLabel = state.currentQualityLabel,
                badgeText = if (state.isDrifted) "点播模式 · 已偏离实时进度" else "24H 频道直播中",
                isLiveBadge = !state.isDrifted,
                isFullscreen = false,
                errorText = state.playerError,
                onTogglePlayPause = onTogglePlayPause,
                onToggleMute = onToggleMute,
                onQualityClick = onQualityClick,
                onToggleFullscreen = onToggleFullscreen,
                onEnterPip = onEnterPip
            )
        }

        // 当前节目信息卡片
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = slot?.program?.title ?: if (state.programsLoading) "正在拉取回放清单…" else "暂无回放节目",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = onRefreshPrograms) {
                            Icon(Icons.Default.Refresh, contentDescription = "刷新清单")
                        }
                    }

                    if (slot != null) {
                        Spacer(Modifier.height(6.dp))
                        val progress = (slot.offsetSec.toFloat() / slot.program.durationSec.coerceAtLeast(1L).toFloat())
                            .coerceIn(0f, 1f)
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(999.dp))
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "本场进度 ${RadioClock.formatDuration(slot.offsetSec)} / ${RadioClock.formatDuration(slot.program.durationSec)}",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "第 ${slot.index + 1}/${state.programs.size} 场 · 总循环 ${RadioClock.formatDuration(slot.totalCycleSec)}",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        if (state.isDrifted) {
                            Spacer(Modifier.height(10.dp))
                            Button(
                                onClick = onResetLiveClock,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("回到 24H 频道实时直播进度")
                            }
                        }
                    } else if (!state.programsError.isNullOrBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = state.programsError,
                            color = MaterialTheme.colorScheme.error,
                            fontSize = 13.sp
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(onClick = onRefreshPrograms) {
                            Text("重试拉取")
                        }
                    } else if (state.programsLoading) {
                        Spacer(Modifier.height(10.dp))
                        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(modifier = Modifier.size(28.dp))
                        }
                    }
                }
            }
        }

        // 接下来播什么（预览未来 8 场）
        if (state.programs.isNotEmpty() && slot != null) {
            item {
                Text(
                    text = "接下来播什么",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            val upcoming = RadioClock.buildSchedule(state.programs, state.driftSec, horizonHours = 24).take(10)
            itemsIndexed(upcoming) { _, entry ->
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = if (entry.isNowPlaying) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surface
                        }
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onJumpProgram(entry.programIndex) }
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AsyncImage(
                            model = entry.program.pic,
                            contentDescription = entry.program.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(width = 88.dp, height = 52.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = entry.program.title,
                                fontSize = 13.sp,
                                fontWeight = if (entry.isNowPlaying) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(4.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (entry.isNowPlaying) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.primary,
                                        shape = RoundedCornerShape(4.dp)
                                    ) {
                                        Text(
                                            text = "正在播放",
                                            color = Color.White,
                                            fontSize = 10.sp,
                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                        )
                                    }
                                    Spacer(Modifier.width(6.dp))
                                }
                                Text(
                                    text = "${RadioClock.formatEpochTime(entry.startEpochSec)} · 时长 ${RadioClock.formatDuration(entry.program.durationSec)}",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
