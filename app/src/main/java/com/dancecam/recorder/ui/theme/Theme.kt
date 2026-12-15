package com.dancecam.recorder.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val RecordRed = Color(0xFFFF453A)
val BrandCyan = Color(0xFF00A88F)
val InkText = Color(0xFF333333)

private val LightColors = lightColorScheme(
    primary = BrandCyan,
    onPrimary = Color.White,
    surface = Color(0xFFF5F5F5),
    onSurface = InkText,
    error = RecordRed,
    background = Color(0xFFF5F5F5),
)

/** 只用 VS Code 风格浅色主题（非纯白）。 */
@Composable
fun DanceCamTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = LightColors, content = content)
}
