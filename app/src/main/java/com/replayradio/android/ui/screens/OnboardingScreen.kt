package com.replayradio.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.replayradio.android.data.model.ProbeResult
import com.replayradio.android.ui.theme.AccentPalette
import com.replayradio.android.ui.theme.parseHexColor

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OnboardingScreen(
    probeLoading: Boolean,
    probeResult: ProbeResult?,
    probeError: String?,
    isLoggedIn: Boolean,
    loggedUname: String,
    canCancel: Boolean,
    onProbe: (String) -> Unit,
    onConfirmSave: (ProbeResult, String, String, String) -> Unit,
    onOpenQrLogin: () -> Unit,
    onCancel: () -> Unit
) {
    var uidInput by remember { mutableStateOf("") }
    var selectedSeriesId by remember { mutableStateOf("") }
    var customName by remember { mutableStateOf("") }
    var selectedAccent by remember { mutableStateOf(AccentPalette.first()) }

    LaunchedEffect(probeResult) {
        if (probeResult != null) {
            selectedSeriesId = probeResult.suggestedId.ifBlank { probeResult.sources.firstOrNull()?.id.orEmpty() }
            customName = probeResult.name
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "噼里啪啦",
            fontSize = 30.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "不预设主播的 24 小时 B 站直播回放电台\n输入主播 UID 或直播间链接，随时打开都在直播中",
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            lineHeight = 20.sp
        )

        Spacer(Modifier.height(14.dp))
        OutlinedButton(onClick = onOpenQrLogin) {
            Text(
                text = if (isLoggedIn) "已登录 B 站 · $loggedUname" else "扫码登录 B 站（解锁 1080P 与发弹幕）"
            )
        }

        Spacer(Modifier.height(20.dp))
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "添加主播频道",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedTextField(
                        value = uidInput,
                        onValueChange = { uidInput = it },
                        label = { Text("B 站 UID 或空间/直播间链接") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = { onProbe(uidInput) },
                        enabled = !probeLoading && uidInput.isNotBlank()
                    ) {
                        if (probeLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = Color.White
                            )
                        } else {
                            Text("检测")
                        }
                    }
                }

                if (!probeError.isNullOrBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = probeError,
                        color = MaterialTheme.colorScheme.error,
                        fontSize = 13.sp
                    )
                }

                if (probeResult != null) {
                    Spacer(Modifier.height(16.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AsyncImage(
                            model = probeResult.face,
                            contentDescription = probeResult.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(54.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = probeResult.name,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                if (probeResult.living) {
                                    Spacer(Modifier.width(8.dp))
                                    Surface(
                                        color = MaterialTheme.colorScheme.primary,
                                        shape = RoundedCornerShape(999.dp)
                                    ) {
                                        Text(
                                            text = "直播中",
                                            color = Color.White,
                                            fontSize = 11.sp,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                            Text(
                                text = "UID: ${probeResult.mid}  ·  房间号: ${probeResult.roomId.ifBlank { "无" }}",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    OutlinedTextField(
                        value = customName,
                        onValueChange = { customName = it },
                        label = { Text("频道显示名（可自定义）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = "选择回放来源（合集 / 系列）",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    if (probeResult.sources.isEmpty()) {
                        Text(
                            text = probeResult.error.ifBlank { "未发现回放合集（仍可添加后看直播间）" },
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            probeResult.sources.forEach { src ->
                                val prefix = if (src.kind == "season") "合集·" else "系列·"
                                FilterChip(
                                    selected = selectedSeriesId == src.id,
                                    onClick = { selectedSeriesId = src.id },
                                    label = { Text("$prefix${src.name} (${src.total})") }
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = "频道主题色",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        AccentPalette.forEach { hex ->
                            val selected = selectedAccent.equals(hex, ignoreCase = true)
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(parseHexColor(hex))
                                    .then(
                                        if (selected) Modifier.border(2.5.dp, Color.White, CircleShape)
                                        else Modifier
                                    )
                                    .clickable { selectedAccent = hex }
                            )
                        }
                    }

                    Spacer(Modifier.height(18.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (canCancel) {
                            OutlinedButton(
                                onClick = onCancel,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("取消")
                            }
                        }
                        Button(
                            onClick = {
                                onConfirmSave(probeResult, selectedSeriesId, customName, selectedAccent)
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("就听 TA 的")
                        }
                    }
                } else if (canCancel) {
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) {
                        Text("返回")
                    }
                }
            }
        }
    }
}
