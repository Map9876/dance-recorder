package com.dancecam.recorder.ui.screens

import com.dancecam.recorder.R
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dancecam.recorder.ui.theme.BrandCyan
import com.dancecam.recorder.ui.theme.InkText
import com.dancecam.recorder.ui.theme.RecordRed

@Composable
fun HomeScreen(
    muted: Boolean,
    onToggleMuted: () -> Unit,
    onStart: () -> Unit,
    onAbout: () -> Unit,
    recording: Boolean,
    onStop: () -> Unit,
) {
    Box(modifier = Modifier.fillMaxSize().background(Color(0xFFF5F5F5))) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.End,
        ) {
            Box(
                modifier = Modifier.size(44.dp).clip(RoundedCornerShape(22.dp))
                    .background(Color(0xFFFFFFFF)).clickable { onAbout() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(R.drawable.ic_info), contentDescription = "关于", tint = Color(0xFF888888))
            }
        }

        Column(
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 96.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // 录制中：App 内同步显示结束录制按钮；否则显示开始录制
            Box(
                modifier = Modifier
                    .fillMaxWidth().padding(horizontal = 40.dp)
                    .height(74.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(if (recording) Color(0xFFFFFFFF) else RecordRed)
                    .clickable { if (recording) onStop() else onStart() },
                contentAlignment = Alignment.Center,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (recording) {
                        Box(Modifier.size(14.dp).clip(RoundedCornerShape(3.dp)).background(RecordRed))
                    } else {
                        Box(Modifier.size(14.dp).clip(RoundedCornerShape(7.dp)).background(Color.White))
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(
                        if (recording) "结束录制" else "开始录制",
                        color = if (recording) RecordRed else Color.White,
                        fontSize = 18.sp, fontWeight = FontWeight.Bold,
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier.clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFFFFFFFF)).clickable { if (!recording) onToggleMuted() }
                    .padding(horizontal = 14.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    if (muted) painterResource(R.drawable.ic_mic_off) else painterResource(R.drawable.ic_mic),
                    contentDescription = null, tint = if (muted) RecordRed else BrandCyan,
                    modifier = Modifier.size(17.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(if (muted) "静音" else "录音", color = InkText, fontSize = 12.sp)
            }
        }
    }
}
