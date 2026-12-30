package com.xingxuan.tv.data

import android.os.Build

/** Picks the right APK for this device's CPU. */
object Abi {
    private val tokens = listOf(
        "arm64-v8a" to Regex("arm64[-_]?v8a|arm64v8|aarch64|arm64"),
        "armeabi-v7a" to Regex("armeabi[-_]?v7a|arm32v7|armv7|(?<!64)[-_]arm(?![0-9a-z])"),
        "x86_64" to Regex("x86[-_]64|x64"),
        "x86" to Regex("(?<![_0-9])x86(?![-_]64)"),
    )

    val device: List<String> = Build.SUPPORTED_ABIS?.toList().orEmpty()

    fun fromFileName(name: String): List<String> {
        val low = name.lowercase()
        return tokens.firstOrNull { it.second.containsMatchIn(low) }?.let { listOf(it.first) } ?: emptyList()
    }

    /**
     * Best asset for this device: a split APK for the most preferred ABI first, then a universal one
     * whose native libraries (when known) include one of our ABIs. Null when nothing can run here.
     */
    fun pick(assets: List<ApkAsset>): ApkAsset? {
        for (abi in device) {
            assets.firstOrNull { Abi.fromFileName(it.name) == listOf(abi) }?.let { return it }
        }
        val universal = assets.filter { fromFileName(it.name).isEmpty() }
        return universal.firstOrNull { it.abis.isEmpty() || it.abis.any { a -> a in device } }
    }

    fun incompatibleReason(entry: AppEntry): String? {
        val min = entry.minSdk
        val en = AppLocale.isEnglish
        if (min != null && min > Build.VERSION.SDK_INT) {
            return if (en) "Requires Android ${sdkName(min)} or later" else "需要 Android ${sdkName(min)} 或更高版本"
        }
        if (pick(entry.release.assets) == null) {
            val needs = entry.release.assets.flatMap { it.abis.ifEmpty { fromFileName(it.name) } }.distinct()
            return if (needs.all { it.contains("64") }) {
                if (en) "Requires a 64-bit device" else "需要 64 位设备"
            } else {
                if (en) "Unsupported CPU architecture" else "这台设备的处理器不受支持"
            }
        }
        return null
    }

    private fun sdkName(sdk: Int) = when (sdk) {
        21, 22 -> "5"; 23 -> "6"; 24, 25 -> "7"; 26, 27 -> "8"; 28 -> "9"; 29 -> "10"; 30 -> "11"
        31, 32 -> "12"; 33 -> "13"; 34 -> "14"; 35 -> "15"; 36 -> "16"; else -> "API $sdk"
    }
}
