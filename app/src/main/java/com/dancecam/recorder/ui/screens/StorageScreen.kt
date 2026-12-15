package com.dancecam.recorder.ui.screens

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dancecam.recorder.R
import androidx.compose.ui.res.painterResource
import com.dancecam.recorder.storage.VideoStoreLogic
import com.dancecam.recorder.ui.theme.BrandCyan
import com.dancecam.recorder.ui.theme.InkText

data class VideoItem(val id: Long, val name: String, val size: Long, val uri: Uri, val duration: Long)

@Composable
fun StorageScreen() {
    val context = LocalContext.current
    // 每次进入都重新查，保证“关掉再进”能看到最新文件
    val videos = remember { queryVideos(context) }
    Box(modifier = Modifier.fillMaxSize().background(Color(0xFFF5F5F5))) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 完整本地路径（系统 API 取 Download 根，适配不同手机），紧顶内容不留大块空白
            val downloadRoot = Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_DOWNLOADS).absolutePath
            val fullPath = VideoStoreLogic.fullDirPath(downloadRoot)
            Text(fullPath, color = BrandCyan, fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
            if (videos.isEmpty()) {
                Text("暂无录制", color = Color(0xFF999999), fontSize = 14.sp,
                    modifier = Modifier.padding(16.dp))
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    contentPadding = PaddingValues(2.dp),
                    modifier = Modifier.fillMaxSize().padding(bottom = 0.dp),
                ) {
                    items(videos, key = { it.id }) { item -> VideoCell(item, context) }
                }
            }
        }
    }
}

@Composable
private fun VideoCell(item: VideoItem, context: Context) {
    val thumb = remember(item.id) { loadThumbnail(context, item.id) }
    Box(
        modifier = Modifier
            .aspectRatio(9f / 16f)
            .padding(1.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(Color(0xFFE0E0E0))
            .clickable { play(context, item.uri) },
    ) {
        if (thumb != null) {
            androidx.compose.foundation.Image(
                bitmap = thumb.asImageBitmap(), contentDescription = null,
                modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
            )
        } else {
            Box(Modifier.fillMaxSize().background(Color(0xFFB0BEC5)))
        }
        // 顶部小工具：分享 / 删除
        Row(Modifier.align(Alignment.TopEnd)) {
            IconButton(onClick = { share(context, item.uri) }, modifier = Modifier.size(28.dp)) {
                Icon(painterResource(R.drawable.ic_share), contentDescription = "分享", tint = Color.White,
                    modifier = Modifier.size(14.dp))
            }
            IconButton(onClick = { delete(context, item.uri) }, modifier = Modifier.size(28.dp)) {
                Icon(painterResource(R.drawable.ic_delete), contentDescription = "删除", tint = Color.White,
                    modifier = Modifier.size(14.dp))
            }
        }
        Text(
            text = formatDuration(item.duration),
            color = Color.White, fontSize = 9.sp,
            modifier = Modifier.align(Alignment.BottomStart).padding(3.dp)
                .background(Color(0x88000000), RoundedCornerShape(3.dp)).padding(horizontal = 3.dp),
        )
        if (VideoStoreLogic.isProbablyIncomplete(item.size)) {
            Text("未完成", color = Color(0xFFFF453A), fontSize = 9.sp,
                modifier = Modifier.align(Alignment.BottomEnd).padding(3.dp))
        }
    }
}

private fun queryVideos(context: Context): List<VideoItem> {
    val list = mutableListOf<VideoItem>()
    val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        MediaStore.Downloads.EXTERNAL_CONTENT_URI
    } else {
        MediaStore.Video.Media.EXTERNAL_CONTENT_URI
    }
    val projection = arrayOf(
        MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME,
        MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DURATION,
    )
    val cursor = context.contentResolver.query(collection, projection, null, null,
        "${MediaStore.MediaColumns.DATE_ADDED} DESC") ?: return list
    cursor.use {
        val idIdx = it.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
        val nameIdx = it.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
        val sizeIdx = it.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
        val durIdx = it.getColumnIndex(MediaStore.MediaColumns.DURATION)
        while (it.moveToNext()) {
            val name = it.getString(nameIdx) ?: continue
            if (!name.startsWith("随拍_")) continue
            val id = it.getLong(idIdx)
            val dur = if (durIdx >= 0) it.getLong(durIdx) else 0L
            val contentUri = ContentUris.withAppendedId(collection, id)
            list.add(VideoItem(id, name, it.getLong(sizeIdx), contentUri, dur))
        }
    }
    return list
}

private fun loadThumbnail(context: Context, id: Long): Bitmap? = try {
    MediaStore.Video.Thumbnails.getThumbnail(
        context.contentResolver, id, MediaStore.Video.Thumbnails.MINI_KIND, null,
    )
} catch (e: Exception) { null }

private fun formatDuration(ms: Long): String {
    val sec = ms / 1000
    return "%02d:%02d".format(sec / 60, sec % 60)
}

private fun share(context: Context, uri: Uri) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = VideoStoreLogic.shareMimeType()
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, "分享"))
}

private fun play(context: Context, uri: Uri) {
    context.startActivity(Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, VideoStoreLogic.shareMimeType())
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    })
}

private fun delete(context: Context, uri: Uri) {
    context.contentResolver.delete(uri, null, null)
}
