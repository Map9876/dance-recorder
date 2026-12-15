package com.dancecam.recorder.util

import android.content.Context

/** Debug 相机的开关与子模式，持久化到本地。 */
object DebugPrefs {
    private const val PREF = "dancecam_debug"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_BARE = "bare" // true=裸相机(纯原生) false=当前版

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    fun isEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_ENABLED, false)

    fun setEnabled(ctx: Context, v: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_ENABLED, v).apply()
    }

    /** 默认裸相机（用户要对比的基线）。 */
    fun isBare(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_BARE, true)

    fun setBare(ctx: Context, v: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_BARE, v).apply()
    }
}
