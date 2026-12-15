package com.dancecam.recorder.storage

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 存储相关的纯逻辑，无 Android 平台依赖，可 JVM 单测。 */
object VideoStoreLogic {
    const val RELATIVE_PATH = "Download/随拍/"

    private val NAME_FORMAT = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.CHINA)

    fun videoFileName(timestampMillis: Long): String =
        "随拍_" + NAME_FORMAT.format(Date(timestampMillis)) + ".mp4"

    fun isPending(pending: Int): Boolean = pending == 1

    fun isProbablyIncomplete(sizeBytes: Long): Boolean = sizeBytes < 4096L

    fun shareMimeType(): String = "video/mp4"

    fun displayPath(name: String): String = RELATIVE_PATH + name

    /** 由系统返回的 Download 根目录拼出完整目录路径（不写死 /storage/emulated/0）。 */
    fun fullDirPath(downloadRoot: String): String = downloadRoot.trimEnd('/') + "/随拍"
}
