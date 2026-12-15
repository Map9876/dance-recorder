package com.dancecam.recorder

import android.content.Context
import android.os.Environment
import java.io.File
import java.io.PrintWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 崩溃自诊断：把未捕获异常写到 Download/随拍/crash.txt。
 * 这样即使 App 闪退，用户也能把崩溃堆栈发回，便于精确定位。
 * 本身用最基础的 try-catch，绝不抛异常。
 */
class CrashHandler(private val ctx: Context) : Thread.UncaughtExceptionHandler {
    private val default = Thread.getDefaultUncaughtExceptionHandler()

    override fun uncaughtException(t: Thread, e: Throwable) {
        try {
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "随拍")
            dir.mkdirs()
            val f = File(dir, "crash.txt")
            PrintWriter(f).use { w ->
                w.println("时间: " + SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(Date()))
                w.println("线程: " + t.name)
                w.println("异常: " + e.javaClass.name + " : " + e.message)
                w.println("堆栈:")
                e.printStackTrace(w)
            }
        } catch (_: Exception) {
        }
        try { default?.uncaughtException(t, e) } catch (_: Exception) { }
    }

    companion object {
        fun install(ctx: Context) {
            try {
                Thread.setDefaultUncaughtExceptionHandler(CrashHandler(ctx.applicationContext))
            } catch (_: Exception) {
            }
        }
    }
}
