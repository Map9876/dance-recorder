package com.dancecam.recorder.util

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat

/** 权限检查与引导。纯逻辑部分 missingFlags 可 JVM 单测；平台部分靠真机验证。 */
object PermissionGate {

    /** 固定顺序返回缺失的权限标识。纯逻辑，无平台依赖。 */
    fun missingFlags(overlay: Boolean, camera: Boolean, mic: Boolean, notif: Boolean): List<String> {
        val m = mutableListOf<String>()
        if (!overlay) m.add("overlay")
        if (!camera) m.add("camera")
        if (!mic) m.add("mic")
        if (!notif) m.add("notif")
        return m
    }

    fun canDrawOverlays(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)

    fun hasPermission(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    fun missing(context: Context): List<String> {
        val overlay = canDrawOverlays(context)
        val camera = hasPermission(context, android.Manifest.permission.CAMERA)
        val mic = hasPermission(context, android.Manifest.permission.RECORD_AUDIO)
        val notif = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            hasPermission(context, android.Manifest.permission.POST_NOTIFICATIONS)
        return missingFlags(overlay, camera, mic, notif)
    }

    fun openOverlaySettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    fun openAppSettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }
}
