package com.dancecam.recorder.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dancecam.recorder.ui.theme.BrandCyan
import com.dancecam.recorder.ui.theme.RecordRed
import com.dancecam.recorder.record.DualCameraProbe
import com.dancecam.recorder.record.DualCameraInfo

private const val REPO_URL = "https://github.com/Map9876/dance-recorder"

@Composable
fun AboutScreen(onBack: () -> Unit, onDebug: () -> Unit) {
    val context = LocalContext.current
    var probeResult by remember { mutableStateOf<DualCameraInfo?>(null) }
    Box(modifier = Modifier.fillMaxSize().background(Color(0xFFF5F5F5))) {
        // 顶部返回按钮（独立于内容，避免外层 clickable 拦截子按钮）
        Text(
            "‹ 返回", color = BrandCyan, fontSize = 15.sp,
            modifier = Modifier.padding(16.dp).clickable { onBack() },
        )
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxSize().padding(32.dp),
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
        ) {
            BrandLogo()
            Spacer(Modifier.height(24.dp))
            Text("边录视频，边看屏幕", color = Color(0xFF333333), fontSize = 16.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text("戴蓝牙耳机可免扬声器串音", color = Color(0xFF999999), fontSize = 12.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(24.dp))
            Box(
                modifier = Modifier.height(40.dp).clip(RoundedCornerShape(20.dp))
                    .background(Color.White).border(1.dp, Color(0xFFE0E0E0), RoundedCornerShape(20.dp))
                    .clickable { openRepo(context) }.padding(horizontal = 20.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("🔗 开源地址", color = BrandCyan, fontSize = 13.sp)
            }
            Spacer(Modifier.height(16.dp))
            Box(
                modifier = Modifier.height(40.dp).clip(RoundedCornerShape(20.dp))
                    .background(Color.White).border(1.dp, Color(0xFFE0E0E0), RoundedCornerShape(20.dp))
                    .clickable { probeResult = DualCameraProbe.probe(context) }.padding(horizontal = 20.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("📷 检测双摄能力", color = BrandCyan, fontSize = 13.sp)
            }
            probeResult?.let { info ->
                Spacer(Modifier.height(14.dp))
                Text(
                    info.summary,
                    color = if (info.supported) BrandCyan else Color(0xFF888888),
                    fontSize = 12.sp, textAlign = TextAlign.Center, lineHeight = 18.sp,
                    modifier = Modifier.background(Color.White, RoundedCornerShape(12.dp)).padding(14.dp),
                )
            }
            Spacer(Modifier.height(16.dp))
            Box(
                modifier = Modifier.height(40.dp).clip(RoundedCornerShape(20.dp))
                    .background(Color(0xFF333333))
                    .clickable { onDebug() }.padding(horizontal = 20.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("⚙ Debug 裸相机（测试原生曝光）", color = Color.White, fontSize = 13.sp)
            }
        }
    }
}

/** 极简 logo：取景框四角 + 录制红点；点击触发四角展开 + 红点脉冲（微交互）。 */
@Composable
private fun BrandLogo() {
    var active by remember { mutableStateOf(false) }
    val corner by animateFloatAsState(if (active) 1f else 0f)
    val pulse by animateFloatAsState(if (active) 1.18f else 1f)
    Box(
        modifier = Modifier.size(120.dp).clip(RoundedCornerShape(8.dp))
            .clickable { active = !active },
        contentAlignment = Alignment.Center,
    ) {
        // 取景框四角：active 时向外展开
        val offset = (corner * 8).dp
        for (c in listOf(Alignment.TopStart, Alignment.TopEnd, Alignment.BottomStart, Alignment.BottomEnd)) {
            Box(
                Modifier.size(22.dp).align(c).padding(offset)
                    .border(3.dp, BrandCyan, RoundedCornerShape(4.dp))
            )
        }
        Box(
            Modifier.size(34.dp).scale(pulse).clip(RoundedCornerShape(50))
                .background(RecordRed)
        )
    }
}

private fun openRepo(context: Context) {
    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(REPO_URL)))
}
